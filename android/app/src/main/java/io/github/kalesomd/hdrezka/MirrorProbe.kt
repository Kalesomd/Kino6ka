package io.github.kalesomd.hdrezka

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

enum class MirrorProbeStatus {
    NOT_CHECKED,
    CHECKING,
    AVAILABLE,
    UNAVAILABLE,
    BROWSER_CHECK,
}

enum class MirrorProbeReason {
    NONE,
    OFFLINE,
    DNS,
    TLS,
    TIMEOUT,
    CONNECT,
    HTTP_403,
    HTTP_404,
    HTTP_5XX,
    HTTP_OTHER,
    REDIRECT_BLOCKED,
    TOO_MANY_REDIRECTS,
    CHALLENGE,
    UNCERTAIN,
    INVALID_URL,
    CANCELLED,
    OTHER,
}

data class MirrorProbeResult(
    val origin: String,
    val url: String,
    val isTarget: Boolean,
    val status: MirrorProbeStatus,
    val reason: MirrorProbeReason = MirrorProbeReason.NONE,
    val httpCode: Int? = null,
    val finalHost: String? = null,
    val finalUrl: String? = null,
    val latencyMs: Long = 0L,
)

data class ProbeRequest(
    val id: Int,
    val origin: String,
    val url: String,
    val isTarget: Boolean,
)

data class ProbeRequestSpec(
    val origin: String,
    val url: String,
    val isTarget: Boolean = false,
)

data class ProbeHttpRequest(
    val url: String,
    val method: String,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val maxBodyBytes: Int,
)

data class ProbeHttpResponse(
    val statusCode: Int,
    val location: String? = null,
    val contentType: String? = null,
    val contentEncoding: String? = null,
    val body: ByteArray? = null,
)

class ProbeCancelledException : IOException("Probe cancelled")

/** Транспорт проверки зеркал; в тестах подменяется локальным стендом. */
interface ProbeTransport {
    fun execute(request: ProbeHttpRequest): ProbeHttpResponse
    fun cancelActive() {}
}

/**
 * Боевой HTTPS-транспорт: только HTTPS, без cookies/авторизации/тел в логах,
 * без обхода проверки сертификата, ручные редиректы (их проверяет MirrorProbe).
 */
class UrlConnectionProbeTransport(
    private val userAgent: String = "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/91.0.4472.114 Mobile Safari/537.36 HDrezkaTV",
) : ProbeTransport {
    private val active = java.util.Collections.synchronizedSet(HashSet<HttpURLConnection>())
    private val cancelled = AtomicBoolean(false)

    override fun execute(request: ProbeHttpRequest): ProbeHttpResponse {
        if (cancelled.get()) throw ProbeCancelledException()
        val url = try {
            URL(request.url)
        } catch (e: Exception) {
            throw IOException("Bad probe URL", e)
        }
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw IOException("Only HTTPS probes are allowed")
        }
        val connection = url.openConnection() as? HttpsURLConnection
            ?: throw IOException("HTTPS connection expected")
        if (cancelled.get()) throw ProbeCancelledException()
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = request.connectTimeoutMs.coerceAtLeast(1)
        connection.readTimeout = request.readTimeoutMs.coerceAtLeast(1)
        connection.requestMethod = request.method
        connection.setRequestProperty("Accept", "text/html,application/xhtml+xml")
        connection.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5")
        // Сервер может игнорировать identity и прислать gzip — обрабатываем явно.
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", userAgent)
        active.add(connection)
        try {
            if (cancelled.get()) throw ProbeCancelledException()
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")
            val contentType = connection.contentType
            val encoding = connection.contentEncoding
            var body: ByteArray? = null
            if (request.method == "GET" && code in 200..299 && request.maxBodyBytes > 0) {
                val input = connection.inputStream
                body = try {
                    readBoundedMaybeGzip(input, encoding, request.maxBodyBytes)
                } finally {
                    runCatching { input.close() }
                }
            }
            return ProbeHttpResponse(code, location, contentType, encoding, body)
        } finally {
            active.remove(connection)
            runCatching { connection.disconnect() }
        }
    }

    override fun cancelActive() {
        cancelled.set(true)
        val snapshot = synchronized(active) { active.toList() }
        for (connection in snapshot) {
            runCatching { connection.disconnect() }
        }
    }

    private fun readBoundedMaybeGzip(
        raw: InputStream,
        encoding: String?,
        maxBytes: Int,
    ): ByteArray {
        val source: InputStream = if (encoding.orEmpty().lowercase().contains("gzip")) {
            GZIPInputStream(raw)
        } else {
            raw
        }
        source.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                val keep = minOf(read, maxBytes - total)
                if (keep > 0) {
                    out.write(buffer, 0, keep)
                    total += keep
                }
                if (total >= maxBytes) break
            }
            return out.toByteArray()
        }
    }
}

/**
 * Проверка одного URL зеркала (FR-8): HEAD, при 200/403/405/501 — один
 * ограниченный GET для проверки тела/проверочной страницы. Редиректы только
 * на HTTPS-хост из allowedHosts, не более 3. Ничего не меняет в приложении.
 */
class MirrorProbe(
    private val transport: ProbeTransport,
    private val allowedHosts: Collection<String>,
    private val online: () -> Boolean = { true },
    private val connectTimeoutMs: Int = 3500,
    private val readTimeoutMs: Int = 4000,
    private val perProbeBudgetMs: Long = 4500L,
    private val maxRedirects: Int = 3,
    private val maxBodyBytes: Int = 65536,
) {
    fun probe(spec: ProbeRequestSpec): MirrorProbeResult {
        val startedNs = System.nanoTime()
        fun elapsedMs(): Long = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNs)
        fun result(
            status: MirrorProbeStatus,
            reason: MirrorProbeReason = MirrorProbeReason.NONE,
            httpCode: Int? = null,
            finalHost: String? = null,
            finalUrl: String? = null,
        ) = MirrorProbeResult(
            origin = spec.origin,
            url = spec.url,
            isTarget = spec.isTarget,
            status = status,
            reason = reason,
            httpCode = httpCode,
            finalHost = finalHost,
            finalUrl = finalUrl,
            latencyMs = elapsedMs(),
        )

        val onlineNow = runCatching { online() }.getOrDefault(true)
        if (!onlineNow) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.OFFLINE)
        }
        val parsedStart = UrlPolicy.parseAllowedUrl(spec.url, allowedHosts)
            ?: return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.INVALID_URL)
        if (parsedStart.host !in UrlPolicy.normalizeAllowedHosts(allowedHosts)) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.INVALID_URL)
        }
        val deadlineNs = startedNs + TimeUnit.MILLISECONDS.toNanos(perProbeBudgetMs.coerceAtLeast(500L))

        fun remainingConnect(): Int {
            val remainMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime()).coerceAtLeast(1L)
            return minOf(connectTimeoutMs.toLong(), remainMs).toInt().coerceAtLeast(1)
        }

        fun remainingRead(): Int {
            val remainMs = TimeUnit.NANOSECONDS.toMillis(deadlineNs - System.nanoTime()).coerceAtLeast(1L)
            return minOf(readTimeoutMs.toLong(), remainMs).toInt().coerceAtLeast(1)
        }

        try {
            val head = follow(parsedStart.raw, "HEAD", ::remainingConnect, ::remainingRead, deadlineNs)
            when (head) {
                is FollowResult.Error -> return result(
                    MirrorProbeStatus.UNAVAILABLE,
                    head.reason,
                    head.httpCode,
                    head.finalHost,
                    head.finalUrl,
                )
                is FollowResult.Ok -> {
                    val code = head.statusCode
                    val needGet = code in 200..299 || code == 403 || code == 405 || code == 501
                    if (!needGet) {
                        return classifyStatusOnlyResult(this, code, head.finalHost, head.finalUrl, ::result)
                    }
                    if (System.nanoTime() >= deadlineNs) {
                        return result(
                            MirrorProbeStatus.UNAVAILABLE,
                            MirrorProbeReason.TIMEOUT,
                            code,
                            head.finalHost,
                            head.finalUrl,
                        )
                    }
                    val get = follow(parsedStart.raw, "GET", ::remainingConnect, ::remainingRead, deadlineNs)
                    when (get) {
                        is FollowResult.Error -> return result(
                            MirrorProbeStatus.UNAVAILABLE,
                            get.reason,
                            get.httpCode,
                            get.finalHost,
                            get.finalUrl,
                        )
                        is FollowResult.Ok -> return classifyGetResult(
                            get.statusCode,
                            get.finalHost,
                            get.finalUrl,
                            get.body,
                            get.contentType,
                            ::result,
                        )
                    }
                }
            }
        } catch (e: ProbeCancelledException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.CANCELLED)
        } catch (e: UnknownHostException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.DNS)
        } catch (e: SSLException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.TLS)
        } catch (e: java.security.cert.CertificateException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.TLS)
        } catch (e: SocketTimeoutException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.TIMEOUT)
        } catch (e: java.io.InterruptedIOException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.CANCELLED)
        } catch (e: ConnectException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.CONNECT)
        } catch (e: NoRouteToHostException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.CONNECT)
        } catch (e: IOException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.CONNECT)
        } catch (e: RuntimeException) {
            return result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.OTHER)
        }
    }

    private sealed class FollowResult {
        data class Ok(
            val statusCode: Int,
            val finalHost: String?,
            val finalUrl: String,
            val body: ByteArray?,
            val contentType: String?,
        ) : FollowResult()

        data class Error(
            val reason: MirrorProbeReason,
            val httpCode: Int? = null,
            val finalHost: String? = null,
            val finalUrl: String? = null,
        ) : FollowResult()
    }

    private fun follow(
        startUrl: String,
        method: String,
        connectTimeout: () -> Int,
        readTimeout: () -> Int,
        deadlineNs: Long,
    ): FollowResult {
        var currentUrl = startUrl
        var redirects = 0
        while (true) {
            if (System.nanoTime() >= deadlineNs) {
                return FollowResult.Error(MirrorProbeReason.TIMEOUT, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            }
            val request = ProbeHttpRequest(
                url = currentUrl,
                method = method,
                connectTimeoutMs = connectTimeout(),
                readTimeoutMs = readTimeout(),
                maxBodyBytes = if (method == "GET") maxBodyBytes else 0,
            )
            val response = try {
                transport.execute(request)
            } catch (e: ProbeCancelledException) {
                throw e
            } catch (e: UnknownHostException) {
                return FollowResult.Error(MirrorProbeReason.DNS, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: SSLException) {
                return FollowResult.Error(MirrorProbeReason.TLS, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: java.security.cert.CertificateException) {
                return FollowResult.Error(MirrorProbeReason.TLS, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: SocketTimeoutException) {
                return FollowResult.Error(MirrorProbeReason.TIMEOUT, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: java.io.InterruptedIOException) {
                throw ProbeCancelledException()
            } catch (e: ConnectException) {
                return FollowResult.Error(MirrorProbeReason.CONNECT, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: NoRouteToHostException) {
                return FollowResult.Error(MirrorProbeReason.CONNECT, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            } catch (e: IOException) {
                return FollowResult.Error(MirrorProbeReason.CONNECT, finalHost = hostOf(currentUrl), finalUrl = currentUrl)
            }
            if (response.statusCode in REDIRECT_CODES) {
                val location = response.location?.trim()
                if (location.isNullOrEmpty()) {
                    return FollowResult.Error(
                        MirrorProbeReason.REDIRECT_BLOCKED,
                        response.statusCode,
                        hostOf(currentUrl),
                        currentUrl,
                    )
                }
                val resolved = resolveLocation(currentUrl, location)
                val blockedHost = resolved?.let { hostOf(it) } ?: hostOfAbsolute(location)
                if (redirects >= maxRedirects) {
                    return FollowResult.Error(
                        MirrorProbeReason.TOO_MANY_REDIRECTS,
                        response.statusCode,
                        blockedHost ?: hostOf(currentUrl),
                        resolved,
                    )
                }
                val target = resolved?.let { UrlPolicy.parseAllowedUrl(it, allowedHosts) }
                if (target == null) {
                    return FollowResult.Error(
                        MirrorProbeReason.REDIRECT_BLOCKED,
                        response.statusCode,
                        blockedHost,
                        resolved,
                    )
                }
                redirects++
                currentUrl = target.raw
                continue
            }
            return FollowResult.Ok(
                statusCode = response.statusCode,
                finalHost = hostOf(currentUrl),
                finalUrl = currentUrl,
                body = response.body,
                contentType = response.contentType,
            )
        }
    }

    private fun classifyStatusOnlyResult(
        probe: MirrorProbe,
        code: Int,
        finalHost: String?,
        finalUrl: String?,
        result: (
            MirrorProbeStatus,
            MirrorProbeReason,
            Int?,
            String?,
            String?,
        ) -> MirrorProbeResult,
    ): MirrorProbeResult = when {
        code == 403 -> result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.HTTP_403, code, finalHost, finalUrl)
        code == 404 -> result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.HTTP_404, code, finalHost, finalUrl)
        code in 500..599 -> result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.HTTP_5XX, code, finalHost, finalUrl)
        code in 400..499 -> result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.HTTP_OTHER, code, finalHost, finalUrl)
        code in 200..299 -> result(MirrorProbeStatus.BROWSER_CHECK, MirrorProbeReason.UNCERTAIN, code, finalHost, finalUrl)
        else -> result(MirrorProbeStatus.UNAVAILABLE, MirrorProbeReason.HTTP_OTHER, code, finalHost, finalUrl)
    }

    private fun classifyGetResult(
        code: Int,
        finalHost: String?,
        finalUrl: String?,
        body: ByteArray?,
        contentType: String?,
        result: (
            MirrorProbeStatus,
            MirrorProbeReason,
            Int?,
            String?,
            String?,
        ) -> MirrorProbeResult,
    ): MirrorProbeResult {
        if (code !in 200..299) {
            return classifyStatusOnlyResult(this, code, finalHost, finalUrl, result)
        }
        val charset = charsetFromContentType(contentType)
        val text = body?.let { String(it, charset) }.orEmpty()
        if (PageErrorClassifier.isChallengeDocument(null, text, text)) {
            return result(MirrorProbeStatus.BROWSER_CHECK, MirrorProbeReason.CHALLENGE, code, finalHost, finalUrl)
        }
        if (hasWorkingPageMarkers(text)) {
            return result(MirrorProbeStatus.AVAILABLE, MirrorProbeReason.NONE, code, finalHost, finalUrl)
        }
        return result(MirrorProbeStatus.BROWSER_CHECK, MirrorProbeReason.UNCERTAIN, code, finalHost, finalUrl)
    }

    private fun charsetFromContentType(contentType: String?): Charset {
        val match = contentType?.let { Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(it) }
        val name = match?.groupValues?.getOrNull(1)?.trim('"', '\'')
        return runCatching { if (name != null) Charset.forName(name) else Charsets.UTF_8 }
            .getOrDefault(Charsets.UTF_8)
    }

    private fun resolveLocation(currentUrl: String, location: String): String? {
        return try {
            val resolved = URI(currentUrl).resolve(location.trim())
            val withoutFragment = URI(
                resolved.scheme,
                resolved.rawAuthority,
                resolved.rawPath,
                resolved.rawQuery,
                null,
            ).toString()
            withoutFragment
        } catch (e: Exception) {
            null
        }
    }

    private fun hostOf(url: String?): String? {
        if (url.isNullOrEmpty()) return null
        return runCatching { URI(url).host?.lowercase()?.trimEnd('.') }.getOrNull()
    }

    private fun hostOfAbsolute(location: String): String? {
        val text = location.trim()
        return try {
            val uri = URI(text)
            if (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) {
                uri.host?.lowercase()?.trimEnd('.')
            } else null
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val WORKING_MARKERS = listOf(
            "id=\"top-head\"",
            "id='top-head'",
            "id=\"top-nav\"",
            "id='top-nav'",
            "b-topnav",
            "b-content__inline",
            "class=\"b-content",
            "class='b-content",
        )

        fun hasWorkingPageMarkers(text: String): Boolean {
            if (text.isEmpty()) return false
            val lower = text.lowercase()
            return WORKING_MARKERS.any { lower.contains(it) }
        }
    }
}

/**
 * Пакетная проверка до 5 зеркал: ограниченный параллелизм, общий дедлайн
 * ≤10 с, отмена при закрытии диалога, колбэки только для актуального запуска.
 */
class MirrorProbeRunner(
    private val allowedHosts: Collection<String>,
    private val transportFactory: () -> ProbeTransport = { UrlConnectionProbeTransport() },
    private val online: () -> Boolean = { true },
    private val connectTimeoutMs: Int = 3500,
    private val readTimeoutMs: Int = 4000,
    private val perProbeBudgetMs: Long = 4500L,
    private val packageBudgetMs: Long = 9500L,
    private val maxParallel: Int = 3,
) {
    class Session internal constructor(
        private val executor: java.util.concurrent.ExecutorService,
        private val transport: ProbeTransport,
        private val cancelled: AtomicBoolean,
        private val futures: List<Future<*>>,
        @Volatile internal var coordinator: Thread? = null,
    ) {
        fun cancel() {
            if (!cancelled.compareAndSet(false, true)) return
            coordinator?.interrupt()
            runCatching { transport.cancelActive() }
            for (future in futures) future.cancel(true)
            executor.shutdownNow()
        }
    }

    fun start(
        specs: List<ProbeRequestSpec>,
        onResult: (Int, MirrorProbeResult) -> Unit,
        onComplete: (List<MirrorProbeResult>) -> Unit,
    ): Session {
        val requests = specs.mapIndexed { index, spec ->
            ProbeRequest(index, spec.origin, spec.url, spec.isTarget)
        }
        val threadCount = maxParallel.coerceAtLeast(1).coerceAtMost(requests.size.coerceAtLeast(1))
        val executor = Executors.newFixedThreadPool(threadCount) { runnable ->
            Thread(runnable, "mirror-probe").apply { isDaemon = true }
        }
        val transport = transportFactory()
        val probe = MirrorProbe(
            transport = transport,
            allowedHosts = allowedHosts,
            online = online,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            perProbeBudgetMs = perProbeBudgetMs,
        )
        val cancelled = AtomicBoolean(false)
        val results = arrayOfNulls<MirrorProbeResult>(requests.size)
        val completion = ExecutorCompletionService<Pair<Int, MirrorProbeResult>>(executor)
        val futures = ArrayList<Future<*>>()
        val startedNs = System.nanoTime()
        for (request in requests) {
            val future = completion.submit(Callable {
                if (cancelled.get()) {
                    return@Callable request.id to cancelledResult(request, 0L)
                }
                val r = try {
                    probe.probe(ProbeRequestSpec(request.origin, request.url, request.isTarget))
                } catch (e: Throwable) {
                    MirrorProbeResult(
                        origin = request.origin,
                        url = request.url,
                        isTarget = request.isTarget,
                        status = MirrorProbeStatus.UNAVAILABLE,
                        reason = MirrorProbeReason.OTHER,
                        latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNs),
                    )
                }
                request.id to r
            })
            futures.add(future)
        }
        val session = Session(
            executor = executor,
            transport = transport,
            cancelled = cancelled,
            futures = futures,
        )
        val coordinator = Thread({
            val deadlineNs = startedNs + TimeUnit.MILLISECONDS.toNanos(packageBudgetMs)
            var completedCount = 0
            var timedOut = false
            try {
                while (completedCount < requests.size && !cancelled.get()) {
                    val remainNs = deadlineNs - System.nanoTime()
                    if (remainNs <= 0L) {
                        timedOut = true
                        break
                    }
                    val done = completion.poll(remainNs, TimeUnit.NANOSECONDS)
                    if (done == null) {
                        timedOut = true
                        break
                    }
                    if (cancelled.get()) break
                    val pair = runCatching { done.get() }.getOrNull()
                    if (pair == null) {
                        completedCount++
                        continue
                    }
                    completedCount++
                    val index = pair.first
                    val result = pair.second
                    results[index] = result
                    runCatching { onResult(index, result) }
                }
                if (cancelled.get()) return@Thread
                if (timedOut) {
                    runCatching { transport.cancelActive() }
                    for (future in futures) future.cancel(true)
                    val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNs)
                    for (request in requests) {
                        if (results[request.id] == null) {
                            val missing = cancelledResult(request, elapsed, MirrorProbeReason.TIMEOUT)
                            results[request.id] = missing
                            runCatching { onResult(request.id, missing) }
                        }
                    }
                }
                val finalList = requests.map { request ->
                    results[request.id] ?: cancelledResult(request, 0L)
                }
                if (!cancelled.get()) runCatching { onComplete(finalList) }
            } catch (e: InterruptedException) {
                // отмена/завершение
            } finally {
                executor.shutdownNow()
                runCatching { transport.cancelActive() }
            }
        }, "mirror-probe-coordinator").apply { isDaemon = true }
        session.coordinator = coordinator
        coordinator.start()
        return session
    }

    private fun cancelledResult(
        request: ProbeRequest,
        elapsedMs: Long,
        reason: MirrorProbeReason = MirrorProbeReason.CANCELLED,
    ): MirrorProbeResult = MirrorProbeResult(
        origin = request.origin,
        url = request.url,
        isTarget = request.isTarget,
        status = MirrorProbeStatus.UNAVAILABLE,
        reason = reason,
        latencyMs = elapsedMs,
    )
}
