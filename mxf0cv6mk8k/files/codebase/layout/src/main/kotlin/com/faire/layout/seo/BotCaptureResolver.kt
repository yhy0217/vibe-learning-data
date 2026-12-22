package com.faire.layout.seo

import com.faire.core.session.useragent.UserAgent
import com.faire.seo.metrics.RobotMetaTagPageType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object BotCaptureResolver {
    private val LOCALE_PREFIX = Regex("^[a-z]{2}(-[a-z]{2})?$")
    private const val HTML_EXTENSION = ".html"
    private val UNSAFE_FILE_NAME_CHARACTERS = Regex("[^a-z0-9_-]")

    fun getPageType(url: String): RobotMetaTagPageType {
        val httpUrl = url.toHttpUrlOrNull() ?: return RobotMetaTagPageType.UNKNOWN
        val segments = httpUrl.pathSegments
            .filter { it.isNotEmpty() }
            .map { it.lowercase() }
        val firstSegment = dropLocalePrefix(segments).firstOrNull() ?: return RobotMetaTagPageType.GENERAL
        return when (firstSegment) {
            "product" -> RobotMetaTagPageType.PRODUCT
            "brand" -> RobotMetaTagPageType.BRAND
            "category" -> RobotMetaTagPageType.CATEGORY
            "suppliers" -> RobotMetaTagPageType.SUPPLIERS
            "discover" -> RobotMetaTagPageType.DISCOVER
            "search" -> RobotMetaTagPageType.SEARCH
            "hub" -> RobotMetaTagPageType.HUB
            "store-type" -> RobotMetaTagPageType.STORE_TYPE
            "direct" -> RobotMetaTagPageType.FAIRE_DIRECT
            "blog" -> RobotMetaTagPageType.BLOG
            else -> RobotMetaTagPageType.UNKNOWN
        }
    }

    fun resolveHtmlFileName(uniqueId: Long, pageType: String, userAgent: String): String {
        return "${uniqueId}_${pageType.toFileNameToken()}_${resolveBotFolder(userAgent)}$HTML_EXTENSION"
    }

    fun resolveBotFolder(userAgent: String): String {
        return (getBotName(userAgent) ?: userAgent).toFileNameToken()
    }

    private fun dropLocalePrefix(segments: List<String>): List<String> {
        val first = segments.firstOrNull() ?: return segments
        return if (LOCALE_PREFIX.matches(first)) segments.drop(1) else segments
    }

    fun getBotName(userAgent: String): String? {
        return UserAgent.ROBOT_USER_AGENT_SUBSTRINGS
            .firstOrNull { userAgent.contains(it, ignoreCase = true) }
    }

    private fun String.toFileNameToken(): String {
        return trim().lowercase().replace(UNSAFE_FILE_NAME_CHARACTERS, "_")
    }
}
