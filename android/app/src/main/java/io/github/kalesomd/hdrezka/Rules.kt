package io.github.kalesomd.hdrezka

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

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

/**
 * Настройки приложения из assets/rules.json.
 * Этапы 1–4: startUrl/mirrors/allowedHosts, pages (keep/focus), adBlock.
 * Секция resume подключается на этапе 5.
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
    companion object {
        private const val TAG = "Rules"
        private const val ASSET_NAME = "rules.json"
        private const val SUPPORTED_SCHEMA_VERSION = 1

        fun load(context: Context): Rules {
            val json = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            return parse(json)
        }

        fun parse(json: String): Rules {
            val root = JSONObject(json)

            val schemaVersion = root.optInt("schemaVersion", 0)
            require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
                "Unsupported rules schemaVersion: $schemaVersion"
            }

            val startUrl = root.optString("startUrl")
            require(startUrl.startsWith("https://")) { "startUrl must be an https URL" }

            val mirrors = root.optJSONArray("mirrors").toStringList()
            val allowedHosts = root.optJSONArray("allowedHosts").toStringList()
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
            require(allowedHosts.isNotEmpty()) { "allowedHosts must not be empty" }

            return Rules(
                startUrl = startUrl,
                mirrors = mirrors,
                allowedHosts = allowedHosts,
                pages = parsePages(root.optJSONObject("pages")),
                keepAlways = root.optJSONArray("keepAlways").toStringList(),
                css = root.optJSONArray("css").toStringList(),
                adBlock = parseAdBlock(root.optJSONObject("adBlock")),
                resume = parseResume(root.optJSONObject("resume")),
                remoteRulesUrl = root.optJSONObject("remoteRules")
                    ?.optString("url")
                    .orEmpty()
                    .takeIf { it.startsWith("https://") }
                    .orEmpty(),
                remoteRulesSha256 = root.optJSONObject("remoteRules")
                    ?.optString("sha256")
                    .orEmpty()
                    .trim()
                    .lowercase(),
            )
        }

        private fun parsePages(pages: JSONObject?): Map<String, PageRule> {
            if (pages == null) return emptyMap()

            val result = linkedMapOf<String, PageRule>()
            for (name in pages.keys()) {
                val page = pages.optJSONObject(name) ?: continue
                val pattern = page.optString("match")
                if (pattern.isEmpty()) continue

                val regex = runCatching { Regex(pattern) }.getOrElse {
                    Log.w(TAG, "Invalid regex for page '$name': $pattern", it)
                    continue
                }
                result[name] = PageRule(
                    match = regex,
                    keep = page.optJSONArray("keep").toStringList(),
                    focus = page.optString("focus").takeIf { it.isNotEmpty() },
                )
            }
            return result
        }

        private fun parseResume(resume: JSONObject?): ResumeRule? {
            if (resume == null) return null
            val selectors = resume.optJSONObject("selectors")
            val extras = resume.optJSONObject("extras")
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

        private fun parseAdBlock(adBlock: JSONObject?): AdBlockRule {
            if (adBlock == null) {
                return AdBlockRule(emptyList(), emptyList(), emptyList(), "skip")
            }

            val patterns = adBlock.optJSONArray("blockUrlPatterns").toStringList()
                .mapNotNull { pattern ->
                    runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrElse {
                        Log.w(TAG, "Invalid adBlock pattern '$pattern'", it)
                        null
                    }
                }

            return AdBlockRule(
                blockHosts = adBlock.optJSONArray("blockHosts").toStringList()
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() },
                blockUrlPatterns = patterns,
                hideSelectors = adBlock.optJSONArray("hideSelectors").toStringList(),
                playerStrategy = adBlock.optJSONObject("player")
                    ?.optString("strategy")
                    ?.takeIf { it.isNotEmpty() }
                    ?: "skip",
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val result = ArrayList<String>(length())
            for (i in 0 until length()) {
                val value = optString(i)
                if (value.isNotEmpty()) result.add(value)
            }
            return result
        }
    }
}
