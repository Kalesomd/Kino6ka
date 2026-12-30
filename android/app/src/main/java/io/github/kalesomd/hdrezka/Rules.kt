package io.github.kalesomd.hdrezka

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

data class PageRule(
    val match: Regex,
    val keep: List<String>,
    val focus: String? = null,
)

data class AdBlockRule(
    val blockHosts: List<String>,
    val blockUrlPatterns: List<Regex>,
    val hideSelectors: List<String>,
    val playerStrategy: String,
)

data class ResumeRule(
    val contentIdSelector: String?,
    val translatorSelector: String?,
    val episodeSelector: String?,
    val videoSelector: String?,
    val seasonAttribute: String?,
    val episodeAttribute: String?,
    val translatorAttribute: String?,
)

class RulesParseException(val code: String, message: String) : IllegalArgumentException(message)

/**
 * Настройки приложения из assets/rules.json.
 * Этапы 1–4: startUrl/mirrors/allowedHosts, pages (keep/focus), adBlock.
 * Секция resume подключается на этапе 5. С этапа 6 parse(..., strict=true)
 * используется для проверки структуры подписанного удалённого пакета до
 * сохранения/применения.
 */
class Rules private constructor(
    val startUrl: String,
    val mirrors: List<String>,
    val allowedHosts: List<String>,
    val pages: Map<String, PageRule>,
    val keepAlways: List<String>,
    val css: List<String>,
    val adBlock: AdBlockRule,
    val resume: ResumeRule?,
    val remoteRulesUrl: String,
    val remoteRulesSha256: String,
) {
    /** Копия правил с другим источником обновлений (для локального стенда/тестов). */
    fun withRemoteRulesSource(url: String, sha256: String = remoteRulesSha256): Rules = Rules(
        startUrl = startUrl,
        mirrors = mirrors,
        allowedHosts = allowedHosts,
        pages = pages,
        keepAlways = keepAlways,
        css = css,
        adBlock = adBlock,
        resume = resume,
        remoteRulesUrl = url,
        remoteRulesSha256 = sha256,
    )

    companion object {
        private const val TAG = "Rules"
        private const val ASSET_NAME = "rules.json"
        private const val SUPPORTED_SCHEMA_VERSION = 1
        private val TOP_LEVEL_KEYS = setOf(
            "schemaVersion", "startUrl", "mirrors", "allowedHosts", "pages",
            "keepAlways", "css", "remoteRules", "adBlock", "resume",
        )
        private val REMOTE_KEYS = setOf("url", "sha256")
        private val HOST_PATTERN = Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$")

        fun load(context: Context): Rules {
            val json = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            return parse(json)
        }

        fun parse(json: String, strict: Boolean = false): Rules {
            val root = try {
                JSONObject(json)
            } catch (e: Exception) {
                if (strict) throw RulesParseException("bad_rules_json", "Invalid rules JSON")
                throw e
            }

            if (strict) {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key !in TOP_LEVEL_KEYS) {
                        throw RulesParseException("bad_rules_structure", "Unknown rules field: $key")
                    }
                }
            }

            val rawSchema = if (root.has("schemaVersion")) root.opt("schemaVersion") else null
            val schemaVersion = when (rawSchema) {
                is Number -> {
                    val d = rawSchema.toDouble()
                    if (d.isFinite() && d == Math.floor(d)) rawSchema.toInt() else -1
                }
                else -> if (strict) -1 else root.optInt("schemaVersion", 0)
            }
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                if (strict) {
                    throw RulesParseException(
                        "unsupported_schema",
                        "Unsupported rules schemaVersion: $schemaVersion",
                    )
                }
                require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
                    "Unsupported rules schemaVersion: $schemaVersion"
                }
            }

            val startUrl = stringField(root, "startUrl", strict, "bad_start_url")
            if (!isHttpsUrl(startUrl)) {
                if (strict) throw RulesParseException("bad_start_url", "startUrl must be an https URL")
                require(startUrl.startsWith("https://")) { "startUrl must be an https URL" }
            }

            val mirrors = arrayField(root, "mirrors", strict, "bad_mirrors")
                .toStringList(strict, "bad_mirrors")
            if (strict) {
                for (mirror in mirrors) {
                    if (!isHttpsUrl(mirror)) {
                        throw RulesParseException("bad_mirrors", "mirror must be an https URL")
                    }
                }
            }

            val allowedHosts = arrayField(root, "allowedHosts", strict, "bad_allowed_hosts")
                .toStringList(strict, "bad_allowed_hosts")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            if (allowedHosts.isEmpty()) {
                if (strict) throw RulesParseException("bad_allowed_hosts", "allowedHosts must not be empty")
                require(allowedHosts.isNotEmpty()) { "allowedHosts must not be empty" }
            }
            if (strict) {
                for (host in allowedHosts) {
                    if (!HOST_PATTERN.matches(host) || host.contains("..")) {
                        throw RulesParseException("bad_allowed_hosts", "Invalid allowed host")
                    }
                }
            }

            val pages = parsePages(root.optJSONObject("pages"), strict, root)
            val keepAlways = arrayField(root, "keepAlways", strict, "bad_keep_always")
                .toStringList(strict, "bad_keep_always", nonBlank = strict)
            val css = arrayField(root, "css", strict, "bad_css")
                .toStringList(strict, "bad_css", nonBlank = strict)
            val remote = parseRemote(root, strict)
            val adBlock = parseAdBlock(root.optJSONObject("adBlock"), strict, root)
            val resume = parseResume(root.optJSONObject("resume"), strict, root)

            return Rules(
                startUrl = startUrl,
                mirrors = mirrors,
                allowedHosts = allowedHosts,
                pages = pages,
                keepAlways = keepAlways,
                css = css,
                adBlock = adBlock,
                resume = resume,
                remoteRulesUrl = remote.first,
                remoteRulesSha256 = remote.second,
            )
        }

        private fun stringField(
            obj: JSONObject,
            key: String,
            strict: Boolean,
            errorCode: String,
        ): String {
            if (strict) {
                if (!obj.has(key) || obj.opt(key) !is String) {
                    throw RulesParseException(errorCode, "$key must be a string")
                }
            }
            return obj.optString(key)
        }

        private fun arrayField(
            obj: JSONObject,
            key: String,
            strict: Boolean,
            errorCode: String,
        ): JSONArray? {
            if (strict) {
                if (!obj.has(key) || obj.opt(key) !is JSONArray) {
                    throw RulesParseException(errorCode, "$key must be an array")
                }
            }
            return obj.optJSONArray(key)
        }

        private fun parsePages(pages: JSONObject?, strict: Boolean, root: JSONObject): Map<String, PageRule> {
            if (strict && (pages == null || !root.has("pages") || root.opt("pages") !is JSONObject)) {
                throw RulesParseException("bad_pages", "pages must be an object")
            }
            if (pages == null) return emptyMap()

            val result = linkedMapOf<String, PageRule>()
            for (name in pages.keys()) {
                val page = pages.optJSONObject(name)
                if (strict && page == null) {
                    throw RulesParseException("bad_pages", "page '$name' must be an object")
                }
                if (page == null) continue
                val pattern = if (strict) {
                    if (page.opt("match") !is String || page.optString("match").isEmpty()) {
                        throw RulesParseException("bad_pages", "page '$name' match must be a string")
                    }
                    page.optString("match")
                } else {
                    page.optString("match")
                }
                if (pattern.isEmpty()) continue

                val regex = runCatching { Regex(pattern) }.getOrElse {
                    if (strict) throw RulesParseException("bad_page_regex", "Invalid regex for page '$name'")
                    Log.w(TAG, "Invalid regex for page '$name': $pattern", it)
                    continue
                }
                if (strict) {
                    if (!page.has("keep") || page.opt("keep") !is JSONArray) {
                        throw RulesParseException("bad_pages", "page '$name' keep must be an array")
                    }
                    if (page.has("focus") && page.opt("focus") !is String) {
                        throw RulesParseException("bad_pages", "page '$name' focus must be a string")
                    }
                }
                result[name] = PageRule(
                    match = regex,
                    keep = page.optJSONArray("keep").toStringList(strict, "bad_pages", nonBlank = strict),
                    focus = page.optString("focus").takeIf { it.isNotEmpty() },
                )
            }
            return result
        }

        private fun parseRemote(root: JSONObject, strict: Boolean): Pair<String, String> {
            val remote = root.optJSONObject("remoteRules")
            if (strict) {
                if (!root.has("remoteRules") || root.opt("remoteRules") !is JSONObject || remote == null) {
                    throw RulesParseException("bad_remote", "remoteRules must be an object")
                }
                val keys = remote.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key !in REMOTE_KEYS) {
                        throw RulesParseException("bad_rules_structure", "Unknown remoteRules field: $key")
                    }
                }
                if (remote.opt("url") !is String || !isHttpsUrl(remote.optString("url"))) {
                    throw RulesParseException("bad_remote", "remoteRules.url must be an https URL")
                }
                if (remote.opt("sha256") !is String ||
                    !remote.optString("sha256").matches(Regex("[0-9a-fA-F]{64}"))
                ) {
                    throw RulesParseException("bad_remote", "remoteRules.sha256 must be SHA-256 hex")
                }
            }
            val url = remote?.optString("url").orEmpty()
                .takeIf { it.startsWith("https://") }
                .orEmpty()
            val sha = remote?.optString("sha256").orEmpty().trim().lowercase()
            return url to sha
        }

        private fun parseResume(resume: JSONObject?, strict: Boolean, root: JSONObject): ResumeRule? {
            if (strict && root.has("resume") && root.opt("resume") !is JSONObject) {
                throw RulesParseException("bad_resume", "resume must be an object")
            }
            if (resume == null) return null
            val selectors = resume.optJSONObject("selectors")
            val extras = resume.optJSONObject("extras")
            if (strict) {
                if (resume.has("contentIdFrom") && resume.opt("contentIdFrom") !is String) {
                    throw RulesParseException("bad_resume", "resume.contentIdFrom must be a string")
                }
                if (resume.has("selectors") && resume.opt("selectors") !is JSONObject) {
                    throw RulesParseException("bad_resume", "resume.selectors must be an object")
                }
                if (resume.has("extras") && resume.opt("extras") !is JSONObject) {
                    throw RulesParseException("bad_resume", "resume.extras must be an object")
                }
                for ((name, obj) in listOf("selectors" to selectors, "extras" to extras)) {
                    if (obj == null) continue
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        if (obj.opt(key) !is String) {
                            throw RulesParseException("bad_resume", "resume.$name.$key must be a string")
                        }
                    }
                }
            }
            val contentIdFrom = resume.optString("contentIdFrom")
            val contentIdSelector = contentIdFrom
                .takeIf { it.startsWith("dom:") }
                ?.removePrefix("dom:")
                ?.takeIf { it.isNotEmpty() }

            return ResumeRule(
                contentIdSelector = contentIdSelector,
                translatorSelector = selectors?.optString("translator")?.takeIf { it.isNotEmpty() },
                episodeSelector = selectors?.optString("episode")?.takeIf { it.isNotEmpty() },
                videoSelector = selectors?.optString("video")?.takeIf { it.isNotEmpty() },
                seasonAttribute = extras?.optString("season")?.takeIf { it.isNotEmpty() },
                episodeAttribute = extras?.optString("episode")?.takeIf { it.isNotEmpty() },
                translatorAttribute = extras?.optString("translator")?.takeIf { it.isNotEmpty() },
            )
        }

        private fun parseAdBlock(adBlock: JSONObject?, strict: Boolean, root: JSONObject): AdBlockRule {
            if (strict && (adBlock == null || !root.has("adBlock") || root.opt("adBlock") !is JSONObject)) {
                throw RulesParseException("bad_adblock", "adBlock must be an object")
            }
            if (adBlock == null) {
                return AdBlockRule(emptyList(), emptyList(), emptyList(), "skip")
            }
            val hostsArray = arrayField(adBlock, "blockHosts", strict, "bad_adblock")
            val patternsArray = arrayField(adBlock, "blockUrlPatterns", strict, "bad_adblock")
            val hideArray = arrayField(adBlock, "hideSelectors", strict, "bad_adblock")
            val hostValues = hostsArray.toStringList(strict, "bad_adblock", nonBlank = strict)
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            if (strict) {
                for (host in hostValues) {
                    if (!HOST_PATTERN.matches(host) || host.contains("..")) {
                        throw RulesParseException("bad_adblock", "Invalid adBlock host")
                    }
                }
            }
            val patterns = patternsArray.toStringList(strict, "bad_adblock")
                .mapNotNull { pattern ->
                    runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrElse {
                        if (strict) throw RulesParseException("bad_adblock_regex", "Invalid adBlock pattern")
                        Log.w(TAG, "Invalid adBlock pattern '$pattern'", it)
                        null
                    }
                }
            val hideSelectors = hideArray.toStringList(strict, "bad_adblock", nonBlank = strict)
            if (strict && adBlock.has("player")) {
                val player = adBlock.opt("player")
                if (player !is JSONObject) {
                    throw RulesParseException("bad_adblock", "adBlock.player must be an object")
                }
                if (player.has("strategy") && player.opt("strategy") !is String) {
                    throw RulesParseException("bad_adblock", "adBlock.player.strategy must be a string")
                }
            }

            return AdBlockRule(
                blockHosts = hostValues,
                blockUrlPatterns = patterns,
                hideSelectors = hideSelectors,
                playerStrategy = adBlock.optJSONObject("player")
                    ?.optString("strategy")
                    ?.takeIf { it.isNotEmpty() }
                    ?: "skip",
            )
        }

        private fun JSONArray?.toStringList(
            strict: Boolean = false,
            errorCode: String = "bad_rules_structure",
            nonBlank: Boolean = false,
        ): List<String> {
            if (this == null) return emptyList()
            val result = ArrayList<String>(length())
            for (i in 0 until length()) {
                val raw = opt(i)
                if (strict && raw !is String) {
                    throw RulesParseException(errorCode, "array item must be a string")
                }
                val value = optString(i)
                if (strict && nonBlank && value.isBlank()) {
                    throw RulesParseException(errorCode, "array item must not be blank")
                }
                if (value.isNotEmpty()) result.add(value)
            }
            return result
        }

        private fun isHttpsUrl(value: String): Boolean {
            if (!value.startsWith("https://")) return false
            return try {
                val url = URL(value)
                url.protocol.equals("https", ignoreCase = true) &&
                    !url.host.isNullOrBlank() &&
                    url.userInfo == null
            } catch (e: Exception) {
                false
            }
        }
    }
}
