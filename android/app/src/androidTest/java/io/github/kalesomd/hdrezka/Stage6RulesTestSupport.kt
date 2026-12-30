package io.github.kalesomd.hdrezka

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/** Вспомогательные средства локального стенда этапа 6 (только androidTest). */
object Stage6RulesTestSupport {

    data class TestKeyPair(val pair: KeyPair) {
        val publicHex: String get() = RulesPackageCrypto.hexEncode(pair.public.encoded)
        val privateKey get() = pair.private
    }

    fun newKeyPair(): TestKeyPair =
        TestKeyPair(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair())

    fun withSelfPin(rulesText: String): String {
        val obj = JSONObject(rulesText)
        val remote = obj.getJSONObject("remoteRules")
        remote.put("sha256", "")
        val pin = RulesIntegrity.canonicalSha256(obj.toString())
        remote.put("sha256", pin)
        return obj.toString()
    }

    fun signPayload(key: TestKeyPair, version: Long, rulesBytes: ByteArray): String {
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(key.privateKey)
        signer.update(RulesPackageCrypto.signingPayload(version, rulesBytes))
        return RulesPackageCrypto.hexEncode(signer.sign())
    }

    fun packageText(
        rulesText: String,
        version: Long,
        key: TestKeyPair,
        signedVersion: Long = version,
        signedRulesBytes: ByteArray? = null,
        shaOverride: String? = null,
        signatureOverride: String? = null,
    ): String {
        val bytes = rulesText.toByteArray(Charsets.UTF_8)
        val signedBytes = signedRulesBytes ?: bytes
        val signature = signatureOverride ?: signPayload(key, signedVersion, signedBytes)
        return JSONObject()
            .put("format", RulesTrust.PACKAGE_FORMAT)
            .put("formatVersion", RulesTrust.PACKAGE_FORMAT_VERSION)
            .put("packageVersion", version)
            .put("rulesSha256", shaOverride ?: RulesPackageCrypto.sha256Hex(bytes))
            .put("rulesHex", RulesPackageCrypto.hexEncode(bytes))
            .put("signature", signature)
            .toString()
    }

    fun modifiedRulesText(
        original: String,
        selfPin: Boolean = true,
        block: (JSONObject) -> Unit,
    ): String {
        val obj = JSONObject(original)
        block(obj)
        val raw = obj.toString()
        return if (selfPin) withSelfPin(raw) else raw
    }

    data class ServerResponse(
        val status: Int,
        val body: ByteArray = ByteArray(0),
        val headers: List<String> = emptyList(),
    )

    class MiniRulesServer {
        private val socket = ServerSocket(0)
        private val running = AtomicBoolean(true)
        private val responses = Collections.synchronizedMap(HashMap<String, ServerResponse>())
        val requests: MutableList<String> = Collections.synchronizedList(ArrayList())
        val port: Int get() = socket.localPort
        private var thread: Thread? = null

        fun start() {
            thread = Thread {
                while (running.get()) {
                    val client = try {
                        socket.accept()
                    } catch (e: Exception) {
                        break
                    }
                    Thread { handle(client) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true; start() }
        }

        fun set(path: String, response: ServerResponse) {
            responses[path] = response
        }

        private fun handle(client: Socket) {
            client.use { s ->
                try {
                    s.soTimeout = 4000
                    val input = BufferedInputStream(s.getInputStream())
                    val header = readHeaders(input)
                    val requestLine = header.lineSequence().firstOrNull().orEmpty()
                    val path = requestLine.substringAfter(' ').substringBefore(' ')
                    requests.add(path)
                    val response = responses[path] ?: ServerResponse(404, "not found".toByteArray())
                    val out = s.getOutputStream()
                    val sb = StringBuilder()
                    sb.append("HTTP/1.1 ").append(response.status).append(" Test\r\n")
                    sb.append("Content-Type: application/json; charset=utf-8\r\n")
                    sb.append("Content-Length: ").append(response.body.size).append("\r\n")
                    for (h in response.headers) sb.append(h).append("\r\n")
                    sb.append("Connection: close\r\n\r\n")
                    out.write(sb.toString().toByteArray(Charsets.UTF_8))
                    out.write(response.body)
                    out.flush()
                } catch (e: Exception) {
                    // timeout/abort — стенд просто закрывает соединение
                }
            }
        }

        private fun readHeaders(input: InputStream): String {
            val out = ByteArrayOutputStream()
            var state = 0
            while (true) {
                val b = input.read()
                if (b < 0) break
                out.write(b)
                state = when {
                    b == '\r'.code && (state == 0 || state == 2) -> state + 1
                    b == '\n'.code && (state == 1 || state == 3) -> state + 1
                    else -> if (b == '\r'.code) 1 else 0
                }
                if (state == 4) break
            }
            return out.toString("UTF-8")
        }

        fun stop() {
            running.set(false)
            runCatching { socket.close() }
        }
    }

    class SocketRulesTransport(
        private val port: Int,
        private val behavior: (RulesHttpRequest) -> Unit = {},
    ) : RulesTransport {
        val requested: MutableList<String> = Collections.synchronizedList(ArrayList())
        override fun execute(request: RulesHttpRequest): RulesHttpResponse {
            val uri = URL(request.url)
            if (uri.protocol != "https") throw AssertionError("Only https allowed: ${request.url}")
            requested.add(uri.host + uri.file)
            behavior(request)
            Socket().use { socket ->
                socket.soTimeout = request.readTimeoutMs
                socket.connect(InetSocketAddress("127.0.0.1", port), request.connectTimeoutMs)
                val out = socket.getOutputStream()
                val req = "GET ${uri.file} HTTP/1.1\r\nHost: ${uri.host}\r\nConnection: close\r\n\r\n"
                out.write(req.toByteArray(Charsets.UTF_8))
                out.flush()
                val input = BufferedInputStream(socket.getInputStream())
                val statusLine = readLine(input)
                val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                var location: String? = null
                while (true) {
                    val line = readLine(input)
                    if (line.isEmpty()) break
                    val name = line.substringBefore(':').lowercase()
                    val value = line.substringAfter(':').trim()
                    if (name == "location") location = value
                }
                val body = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                val limit = request.maxBytes + 1
                while (true) {
                    val r = input.read(buffer)
                    if (r < 0) break
                    if (total + r > limit) {
                        body.write(buffer, 0, maxOf(0, limit - total))
                        total = limit
                        break
                    }
                    body.write(buffer, 0, r)
                    total += r
                }
                return RulesHttpResponse(code, location, body.toByteArray())
            }
        }

        private fun readLine(input: InputStream): String {
            val out = ByteArrayOutputStream()
            var prev = -1
            while (true) {
                val b = input.read()
                if (b < 0) break
                if (b == '\n'.code) {
                    if (prev == '\r'.code) {
                        val bytes = out.toByteArray()
                        return String(bytes, 0, maxOf(0, bytes.size - 1), Charsets.UTF_8)
                    }
                }
                out.write(b)
                prev = b
            }
            return out.toString("UTF-8")
        }
    }
}
