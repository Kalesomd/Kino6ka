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

/**
 * Настройки приложения из assets/rules.json.
 * На этапе 1 используются startUrl/mirrors/allowedHosts, остальные секции
 * (pages, adBlock, resume) подключаются на следующих этапах.
 */
class Rules private constructor(
    val startUrl: String,
    val mirrors: List<String>,
    val allowedHosts: List<String>,
    val pages: Map<String, PageRule>,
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
