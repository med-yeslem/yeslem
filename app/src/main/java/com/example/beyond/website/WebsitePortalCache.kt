package com.example.beyond.website

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object WebsitePortalCache {

    private const val PREFS_NAME = "beyond_website_portal_cache"
    private const val MAX_CACHED_CHANNELS = 250

    private fun keyForUrl(websiteUrl: String): String {
        return "portal_${websiteUrl.trim().lowercase().hashCode()}"
    }

    fun load(context: Context, websiteUrl: String): WebsiteExtractedCatalog? {
        val cleanUrl = websiteUrl.trim()
        if (cleanUrl.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(keyForUrl(cleanUrl), null)?.trim().orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val parsed = WebsiteTransformationBridge.parseExtractedCatalogJson(raw, cleanUrl)
            if (parsed.channels.isEmpty() && parsed.categories.isEmpty()) null else parsed
        }.getOrNull()
    }

    fun save(context: Context, websiteUrl: String, catalog: WebsiteExtractedCatalog) {
        val cleanUrl = websiteUrl.trim()
        if (cleanUrl.isBlank() || catalog.channels.isEmpty()) return
        runCatching {
            val root = JSONObject().apply {
                put("siteTitle", catalog.siteTitle)
                put("hasFgCodeInput", catalog.hasFgCodeInput)
                put("fgCodeSubmitted", catalog.fgCodeSubmitted)
                put("cachedAtMs", System.currentTimeMillis())
                put(
                    "categories",
                    JSONArray().apply {
                        catalog.categories.take(40).forEach { cat ->
                            put(JSONObject().apply { put("name", cat.name) })
                        }
                    }
                )
                put(
                    "channels",
                    JSONArray().apply {
                        catalog.channels.take(MAX_CACHED_CHANNELS).forEach { ch ->
                            put(
                                JSONObject().apply {
                                    put("id", ch.id)
                                    put("name", ch.name)
                                    put("category", ch.category)
                                    put("logoUrl", ch.logoUrl)
                                    put("streamUrl", ch.streamUrl)
                                    put("pageUrl", ch.pageUrl)
                                    put("actionSelector", ch.actionSelector)
                                    put("isLive", ch.isLive)
                                    put("preferWebPlayer", ch.preferWebPlayer)
                                }
                            )
                        }
                    }
                )
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(keyForUrl(cleanUrl), root.toString())
                .apply()
        }
    }

    fun clear(context: Context, websiteUrl: String) {
        val cleanUrl = websiteUrl.trim()
        if (cleanUrl.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(keyForUrl(cleanUrl))
            .apply()
    }
}
