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
