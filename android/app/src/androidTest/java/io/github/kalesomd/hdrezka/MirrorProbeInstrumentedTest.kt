package io.github.kalesomd.hdrezka

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Инструментальный стенд диагностики зеркал: локальный HTTP-сервер на
 * 127.0.0.1 и тестовый транспорт, маппинг проверенных HTTPS-адресов
 * allow-list на этот стенд. Боевой TLS/UrlPolicy не отключаются.
 */
@RunWith(AndroidJUnit4::class)
class MirrorProbeInstrumentedTest {

    private lateinit var server: MiniHttpServer
    private val hosts = listOf("a.example", "b.example")

    @Before
    fun setUp() {
        server = MiniHttpServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private class MiniHttpServer {
        private val serverSocket = ServerSocket(0)
        private val running = AtomicBoolean(true)
        private var thread: Thread? = null
        val port: Int get() = serverSocket.localPort

        fun start() {
            thread = Thread {
                while (running.get()) {
                    val socket = try {
                        serverSocket.accept()
                    } catch (e: Exception) {
                        break
                    }
                    Thread { handle(socket) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true; start() }
        }

        private fun handle(socket: Socket) {
            socket.use { s ->
                try {
                    s.soTimeout = 3000
                    val input = BufferedInputStream(s.getInputStream())
                    val header = readHeaders(input)
                    val first = header.lineSequence().firstOrNull().orEmpty()
                    val method = first.substringBefore(' ')
                    val path = first.substringAfter(' ').substringBefore(' ').substringBefore('?')
                    when (path) {
                        "/ok" -> respond(s, 200, workingPage(), head = method == "HEAD")
                        "/challenge" -> respond(
                            s,
                            200,
                            "<html><head><title>Проверяем, что вы не бот!</title>" +
                                "<script id=\"anubis_challenge\">{}</script></head><body>Загрузка...</body></html>",
                            head = method == "HEAD",
                        )
                        "/forbidden" -> respond(s, 403, "forbidden", head = method == "HEAD")
                        "/error" -> respond(s, 503, "error", head = method == "HEAD")
                        "/redirect" -> respond(
                            s,
                            302,
                            "",
                            extraHeaders = listOf("Location: https://b.example/ok"),
                            head = method == "HEAD",
                        )
                        "/redirect-evil" -> respond(
                            s,
                            302,
                            "",
                            extraHeaders = listOf("Location: https://evil.example/"),
                            head = method == "HEAD",
                        )
                        "/slow" -> {
                            Thread.sleep(900)
                            runCatching { respond(s, 200, workingPage(), head = method == "HEAD") }
                        }
                        else -> respond(s, 404, "not found", head = method == "HEAD")
                    }
                } catch (e: Exception) {
                    // клиент отменён/таймаут — стенд просто закрывает соединение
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

        private fun respond(
            socket: Socket,
            code: Int,
            body: String,
            extraHeaders: List<String> = emptyList(),
            head: Boolean,
        ) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val out = socket.getOutputStream()
            val sb = StringBuilder()
            sb.append("HTTP/1.1 ").append(code).append(" Test\r\n")
            sb.append("Content-Type: text/html; charset=utf-8\r\n")
            sb.append("Content-Length: ").append(bytes.size).append("\r\n")
            for (h in extraHeaders) sb.append(h).append("\r\n")
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            if (!head) out.write(bytes)
            out.flush()
        }

        private fun workingPage(): String =
            "<!doctype html><html><head><title>HDrezka</title></head><body>" +
                "<div id=\"top-head\"></div><div class=\"b-content\"></div></body></html>"

        fun stop() {
            running.set(false)
            runCatching { serverSocket.close() }
        }
    }

    private class SocketTestTransport(private val port: Int) : ProbeTransport {
        @Volatile private var cancelled = false
        val requested = java.util.Collections.synchronizedList(ArrayList<String>())

        override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
            if (cancelled) throw ProbeCancelledException()
            val uri = URL(request.url)
            if (uri.protocol != "https") throw AssertionError("Only https URLs allowed")
            requested.add(uri.host + uri.file)
            try {
                Socket().use { socket ->
                    socket.soTimeout = request.readTimeoutMs
                    socket.connect(java.net.InetSocketAddress("127.0.0.1", port), request.connectTimeoutMs)
                    val out = socket.getOutputStream()
                    val path = uri.file
                    val req = StringBuilder()
                    req.append(request.method).append(' ').append(path).append(" HTTP/1.1\r\n")
                    req.append("Host: ").append(uri.host).append("\r\n")
                    req.append("Connection: close\r\n\r\n")
                    out.write(req.toString().toByteArray(Charsets.UTF_8))
                    out.flush()
                    val input = BufferedInputStream(socket.getInputStream())
                    val statusLine = readLine(input)
                    val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                    var location: String? = null
                    var contentType: String? = null
                    var contentLength = 0
                    while (true) {
                        val line = readLine(input)
                        if (line.isEmpty()) break
                        val name = line.substringBefore(':').lowercase()
                        val value = line.substringAfter(':').trim()
                        when (name) {
                            "location" -> location = value
                            "content-type" -> contentType = value
                            "content-length" -> contentLength = value.toIntOrNull() ?: 0
                        }
                    }
                    var body: ByteArray? = null
                    if (request.method == "GET" && code in 200..299) {
                        val limit = minOf(contentLength, request.maxBodyBytes)
                        val bytes = ByteArray(limit)
                        var readTotal = 0
                        while (readTotal < limit) {
                            val r = input.read(bytes, readTotal, limit - readTotal)
                            if (r < 0) break
                            readTotal += r
                        }
                        body = bytes.copyOf(readTotal)
                    }
                    return ProbeHttpResponse(code, location, contentType, null, body)
                }
            } catch (e: java.net.SocketTimeoutException) {
                throw e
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
            return out.toString("UTF-8").trimEnd('\r')
        }

        override fun cancelActive() {
            cancelled = true
        }
    }

    @Test
    fun standResponsesClassifyCorrectlyAndRedirectStaysOnAllowedHost() {
        val transport = SocketTestTransport(server.port)
        val probe = MirrorProbe(
            transport,
            hosts,
            connectTimeoutMs = 400,
            readTimeoutMs = 400,
            perProbeBudgetMs = 1000,
        )
        val ok = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/ok"))
        assertEquals(MirrorProbeStatus.AVAILABLE, ok.status)
        assertEquals("a.example", ok.finalHost)

        val challenge = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/challenge"))
        assertEquals(MirrorProbeStatus.BROWSER_CHECK, challenge.status)
        assertEquals(MirrorProbeReason.CHALLENGE, challenge.reason)

        val forbidden = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/forbidden"))
        assertEquals(MirrorProbeStatus.UNAVAILABLE, forbidden.status)
        assertEquals(403, forbidden.httpCode)

        val error = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/error"))
        assertEquals(MirrorProbeReason.HTTP_5XX, error.reason)
        assertEquals(503, error.httpCode)

        val redirect = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/redirect"))
        assertEquals(MirrorProbeStatus.AVAILABLE, redirect.status)
        assertEquals("b.example", redirect.finalHost)
        assertTrue(transport.requested.contains("b.example/ok"))

        val evil = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/redirect-evil"))
        assertEquals(MirrorProbeStatus.UNAVAILABLE, evil.status)
        assertEquals(MirrorProbeReason.REDIRECT_BLOCKED, evil.reason)
        assertEquals("evil.example", evil.finalHost)
        assertTrue(transport.requested.none { it.startsWith("evil.example") })
    }

    @Test
    fun probeTimesOutAndProductionTransportRejectsNonHttps() {
        val probe = MirrorProbe(
            SocketTestTransport(server.port),
            hosts,
            connectTimeoutMs = 150,
            readTimeoutMs = 150,
            perProbeBudgetMs = 450,
        )
        val started = System.nanoTime()
        val slow = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/slow"))
        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertEquals(MirrorProbeStatus.UNAVAILABLE, slow.status)
        assertTrue(slow.reason == MirrorProbeReason.TIMEOUT || slow.reason == MirrorProbeReason.CANCELLED)
        assertTrue("elapsed=$elapsed", elapsed < 1500)

        val error = runCatching {
            UrlConnectionProbeTransport().execute(ProbeHttpRequest("http://a.example/", "GET", 200, 200, 1024))
        }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test
    fun runnerCancelStopsCallbacksWithinBudget() {
        val transport = SocketTestTransport(server.port)
        val callbackCount = java.util.concurrent.atomic.AtomicInteger(0)
        val completed = CountDownLatch(1)
        val runner = MirrorProbeRunner(
            allowedHosts = hosts,
            transportFactory = { transport },
            connectTimeoutMs = 200,
            readTimeoutMs = 200,
            perProbeBudgetMs = 800,
            packageBudgetMs = 1500,
            maxParallel = 2,
        )
        val session = runner.start(
            listOf(
                ProbeRequestSpec("https://a.example", "https://a.example/slow"),
                ProbeRequestSpec("https://a.example", "https://a.example/slow"),
            ),
            onResult = { _, _ -> callbackCount.incrementAndGet() },
            onComplete = { completed.countDown() },
        )
        Thread.sleep(80)
        session.cancel()
        Thread.sleep(250)
        assertEquals(0, callbackCount.get())
        assertTrue(!completed.await(150, TimeUnit.MILLISECONDS))
    }
}
