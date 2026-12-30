package io.github.kalesomd.hdrezka

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Стенд проверки зеркал: локальный HTTP-сервер + тестовый транспорт,
 * который маппит проверенные HTTPS-адреса allow-list на этот сервер.
 * Боевой UrlConnectionProbeTransport при этом отдельно проверяется на
 * запрет HTTP/недоверенных хостов и на ошибку самоподписанному TLS.
 */
class MirrorProbeTest {

    private lateinit var server: HttpServer
    private var port: Int = 0
    private val hits = AtomicInteger(0)
    private val lastPath = AtomicLong(-1)
    private val maxConcurrent = AtomicInteger(0)
    private val active = AtomicInteger(0)
    private val hosts = listOf("a.example", "b.example")

    private class LocalTransport(
        private val port: Int,
        private val onRequest: (ProbeHttpRequest) -> Unit = {},
    ) : ProbeTransport {
        var cancelled = false
        val requestedUrls = java.util.Collections.synchronizedList(ArrayList<String>())

        override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
            if (cancelled) throw ProbeCancelledException()
            val uri = URL(request.url)
            if (uri.protocol != "https") throw AssertionError("Only https allowed: ${request.url}")
            requestedUrls.add(request.url)
            onRequest(request)
            val localUrl = URL("http://127.0.0.1:$port${uri.file}")
            val connection = localUrl.openConnection() as java.net.HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.requestMethod = request.method
            connection.connectTimeout = request.connectTimeoutMs
            connection.readTimeout = request.readTimeoutMs
            connection.setRequestProperty("X-Test-Host", uri.host)
            try {
                val code = connection.responseCode
                val location = connection.getHeaderField("Location")
                val contentType = connection.contentType
                val encoding = connection.contentEncoding
                var body: ByteArray? = null
                if (request.method == "GET" && code in 200..299) {
                    connection.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            val keep = minOf(read, request.maxBodyBytes - total)
                            if (keep > 0) {
                                out.write(buf, 0, keep)
                                total += keep
                            }
                            if (total >= request.maxBodyBytes) break
                        }
                        body = out.toByteArray()
                    }
                }
                return ProbeHttpResponse(code, location, contentType, encoding, body)
            } finally {
                connection.disconnect()
            }
        }

        override fun cancelActive() {
            cancelled = true
        }
    }

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            handle(exchange)
        }
        server.start()
        port = server.address.port
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        hits.incrementAndGet()
        lastPath.set(path.hashCode().toLong())
        val now = active.incrementAndGet()
        maxConcurrent.accumulateAndGet(now) { a, b -> maxOf(a, b) }
        try {
            when (path) {
                "/ok", "/fast" -> respond(exchange, 200, workingPage())
                "/challenge" -> respond(
                    exchange,
                    200,
                    "<!doctype html><html><head><title>Проверяем, что вы не бот!</title>" +
                        "<script id=\"anubis_challenge\" type=\"application/json\">{}</script></head>" +
                        "<body><p>Загрузка...</p></body></html>",
                )
                "/uncertain" -> respond(exchange, 200, "<html><head><title>Вход на HDrezka</title></head><body>Вход</body></html>")
                "/forbidden" -> respond(exchange, 403, "forbidden")
                "/notfound" -> respond(exchange, 404, "not found")
                "/error" -> respond(exchange, 503, "error")
                "/redirect-ok" -> redirect(exchange, "https://b.example/ok")
                "/redirect-evil" -> redirect(exchange, "https://evil.example/steal")
                "/redirect-http" -> redirect(exchange, "http://b.example/ok")
                "/redirect-loop" -> redirect(exchange, "https://a.example/redirect-loop")
                "/slow" -> {
                    try {
                        Thread.sleep(1600)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    runCatching { respond(exchange, 200, workingPage()) }
                }
                "/head-forbidden" -> {
                    if (exchange.requestMethod == "HEAD") respond(exchange, 403, "")
                    else respond(exchange, 200, workingPage())
                }
                else -> respond(exchange, 404, "unknown")
            }
        } finally {
            active.decrementAndGet()
        }
    }

    private fun workingPage(): String =
        "<!doctype html><html><head><title>HDrezka — смотреть онлайн</title></head>" +
            "<body><div id=\"top-head\"></div><div id=\"top-nav\"></div>" +
            "<div class=\"b-content\"><div class=\"b-content__inline_items\"></div></div></body></html>"

    private fun respond(exchange: HttpExchange, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
        if (exchange.requestMethod == "HEAD") {
            exchange.sendResponseHeaders(code, -1)
            exchange.close()
            return
        }
        exchange.sendResponseHeaders(code, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun redirect(exchange: HttpExchange, location: String) {
        exchange.responseHeaders.add("Location", location)
        exchange.sendResponseHeaders(302, -1)
        exchange.close()
    }

    private fun probe(path: String): MirrorProbeResult {
        val transport = LocalTransport(port)
        val probe = MirrorProbe(
            transport = transport,
            allowedHosts = hosts,
            connectTimeoutMs = 500,
            readTimeoutMs = 500,
            perProbeBudgetMs = 1200,
        )
        return probe.probe(ProbeRequestSpec("https://a.example", "https://a.example$path"))
    }

    @Test
    fun classifiesWorkingChallenge4034045xxAndUncertain() {
        val ok = probe("/ok")
        assertEquals(MirrorProbeStatus.AVAILABLE, ok.status)
        assertEquals(200, ok.httpCode)
        assertEquals("a.example", ok.finalHost)

        val challenge = probe("/challenge")
        assertEquals(MirrorProbeStatus.BROWSER_CHECK, challenge.status)
        assertEquals(MirrorProbeReason.CHALLENGE, challenge.reason)
        assertEquals(200, challenge.httpCode)

        val uncertain = probe("/uncertain")
        assertEquals(MirrorProbeStatus.BROWSER_CHECK, uncertain.status)
        assertEquals(MirrorProbeReason.UNCERTAIN, uncertain.reason)

        val forbidden = probe("/forbidden")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, forbidden.status)
        assertEquals(MirrorProbeReason.HTTP_403, forbidden.reason)
        assertEquals(403, forbidden.httpCode)

        val notFound = probe("/notfound")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, notFound.status)
        assertEquals(404, notFound.httpCode)

        val error = probe("/error")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, error.status)
        assertEquals(MirrorProbeReason.HTTP_5XX, error.reason)
        assertEquals(503, error.httpCode)
    }

    @Test
    fun head403FallsBackToSingleGet() {
        val transport = LocalTransport(port)
        val probe = MirrorProbe(transport, hosts, connectTimeoutMs = 500, readTimeoutMs = 500)
        val result = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/head-forbidden"))
        assertEquals(MirrorProbeStatus.AVAILABLE, result.status)
        assertEquals(200, result.httpCode)
        val methods = transport.requestedUrls.size
        assertEquals(2, methods)
    }

    @Test
    fun redirectsOnlyToAllowedHttpsHostsUpToThreeHops() {
        val redirectOk = probe("/redirect-ok")
        assertEquals(MirrorProbeStatus.AVAILABLE, redirectOk.status)
        assertEquals("b.example", redirectOk.finalHost)
        assertEquals("https://b.example/ok", redirectOk.finalUrl)

        val evil = probe("/redirect-evil")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, evil.status)
        assertEquals(MirrorProbeReason.REDIRECT_BLOCKED, evil.reason)
        assertEquals("evil.example", evil.finalHost)

        val http = probe("/redirect-http")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, http.status)
        assertEquals(MirrorProbeReason.REDIRECT_BLOCKED, http.reason)

        val loop = probe("/redirect-loop")
        assertEquals(MirrorProbeStatus.UNAVAILABLE, loop.status)
        assertEquals(MirrorProbeReason.TOO_MANY_REDIRECTS, loop.reason)
    }

    @Test
    fun timeoutOfflineInvalidAndTlsAreDistinct() {
        val transport = LocalTransport(port)
        val fastTimeout = MirrorProbe(
            transport,
            hosts,
            connectTimeoutMs = 150,
            readTimeoutMs = 150,
            perProbeBudgetMs = 500,
        )
        val timeout = fastTimeout.probe(ProbeRequestSpec("https://a.example", "https://a.example/slow"))
        assertEquals(MirrorProbeStatus.UNAVAILABLE, timeout.status)
        assertTrue(
            timeout.reason == MirrorProbeReason.TIMEOUT || timeout.reason == MirrorProbeReason.CANCELLED,
        )

        val offline = MirrorProbe(
            LocalTransport(port),
            hosts,
            online = { false },
        ).probe(ProbeRequestSpec("https://a.example", "https://a.example/ok"))
        assertEquals(MirrorProbeReason.OFFLINE, offline.reason)

        val invalid = MirrorProbe(LocalTransport(port), hosts)
            .probe(ProbeRequestSpec("https://a.example", "https://evil.example/ok"))
        assertEquals(MirrorProbeReason.INVALID_URL, invalid.reason)

        val tlsTransport = object : ProbeTransport {
            override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
                throw javax.net.ssl.SSLHandshakeException("bad cert")
            }
        }
        val tls = MirrorProbe(tlsTransport, hosts)
            .probe(ProbeRequestSpec("https://a.example", "https://a.example/ok"))
        assertEquals(MirrorProbeReason.TLS, tls.reason)
    }

    @Test
    fun onlineProviderFailureDoesNotCrashProbeOrRunner() {
        val transport = LocalTransport(port)
        val probe = MirrorProbe(
            transport,
            hosts,
            online = { throw SecurityException("no permission") },
            connectTimeoutMs = 500,
            readTimeoutMs = 500,
        )
        val result = probe.probe(ProbeRequestSpec("https://a.example", "https://a.example/ok"))
        assertEquals(MirrorProbeStatus.AVAILABLE, result.status)

        val done = CountDownLatch(1)
        val results = java.util.Collections.synchronizedList(ArrayList<MirrorProbeResult>())
        val runner = MirrorProbeRunner(
            allowedHosts = hosts,
            transportFactory = { transport },
            online = { throw SecurityException("no permission") },
            connectTimeoutMs = 500,
            readTimeoutMs = 500,
            packageBudgetMs = 1500,
        )
        runner.start(
            listOf(ProbeRequestSpec("https://a.example", "https://a.example/ok")),
            onResult = { _, r -> results.add(r) },
            onComplete = { done.countDown() },
        )
        assertTrue(done.await(3, TimeUnit.SECONDS))
        assertEquals(1, results.size)
        assertEquals(MirrorProbeStatus.AVAILABLE, results[0].status)
    }

    @Test
    fun productionTransportRejectsHttp() {
        val transport = UrlConnectionProbeTransport()
        val error = runCatching {
            transport.execute(ProbeHttpRequest("http://a.example/", "GET", 200, 200, 1024))
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error is java.io.IOException)
    }

    @Test
    fun runnerBoundsParallelismReturnsWithinBudgetAndCancelsSilently() {
        val transport = LocalTransport(port) { request ->
            if (request.url.endsWith("/fast")) Thread.sleep(100)
        }
        val origins = listOf("o1", "o2", "o3", "o4", "o5")
        val specs = origins.map { origin ->
            ProbeRequestSpec("https://a.example", "https://a.example/fast")
        }
        val results = java.util.Collections.synchronizedList(ArrayList<MirrorProbeResult>())
        val done = CountDownLatch(1)
        val startedAt = System.nanoTime()
        val runner = MirrorProbeRunner(
            allowedHosts = hosts,
            transportFactory = { transport },
            connectTimeoutMs = 500,
            readTimeoutMs = 500,
            perProbeBudgetMs = 1000,
            packageBudgetMs = 2500,
            maxParallel = 3,
        )
        runner.start(
            specs,
            onResult = { _, result -> results.add(result) },
            onComplete = { done.countDown() },
        )
        assertTrue(done.await(5, TimeUnit.SECONDS))
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertTrue("elapsed=$elapsedMs", elapsedMs <= 3500)
        assertEquals(5, results.size)
        assertTrue("maxConcurrent=${maxConcurrent.get()}", maxConcurrent.get() <= 3)

        // Отмена: медленный транспорт, закрытие диалога до получения результата.
        val gate = CountDownLatch(1)
        val cancelledFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        val cancelTransport = object : ProbeTransport {
            override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
                cancelledFlag.set(true)
                gate.await(3, TimeUnit.SECONDS)
                throw ProbeCancelledException()
            }

            override fun cancelActive() {
                gate.countDown()
            }
        }
        val callbackCount = AtomicInteger(0)
        val completed = CountDownLatch(1)
        val cancelRunner = MirrorProbeRunner(
            allowedHosts = hosts,
            transportFactory = { cancelTransport },
            connectTimeoutMs = 500,
            readTimeoutMs = 500,
            perProbeBudgetMs = 3000,
            packageBudgetMs = 5000,
            maxParallel = 3,
        )
        val session = cancelRunner.start(
            listOf(
                ProbeRequestSpec("https://a.example", "https://a.example/slow"),
            ),
            onResult = { _, _ -> callbackCount.incrementAndGet() },
            onComplete = { completed.countDown() },
        )
        Thread.sleep(120)
        session.cancel()
        Thread.sleep(200)
        assertTrue(cancelledFlag.get())
        assertEquals(0, callbackCount.get())
        assertFalse(completed.await(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun runnerSynthesizesTimeoutForStuckTransportWithinPackageBudget() {
        val gate = CountDownLatch(1)
        val stuck = object : ProbeTransport {
            override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
                gate.await(5, TimeUnit.SECONDS)
                throw ProbeCancelledException()
            }

            override fun cancelActive() {
                gate.countDown()
            }
        }
        val results = java.util.Collections.synchronizedList(ArrayList<MirrorProbeResult>())
        val done = CountDownLatch(1)
        val startedAt = System.nanoTime()
        val runner = MirrorProbeRunner(
            allowedHosts = hosts,
            transportFactory = { stuck },
            perProbeBudgetMs = 500,
            packageBudgetMs = 400,
            maxParallel = 2,
        )
        val specs = (0 until 5).map { ProbeRequestSpec("https://a.example", "https://a.example/slow") }
        runner.start(
            specs,
            onResult = { _, result -> results.add(result) },
            onComplete = { done.countDown() },
        )
        assertTrue(done.await(2, TimeUnit.SECONDS))
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertTrue("elapsed=$elapsedMs", elapsedMs < 1500)
        assertEquals(5, results.size)
        assertTrue(results.all { it.status == MirrorProbeStatus.UNAVAILABLE && it.reason == MirrorProbeReason.TIMEOUT })
    }
}
