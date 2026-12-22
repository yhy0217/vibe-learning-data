package com.faire.shop_integration.backfill

import com.faire.shop_integration.syncpos.shopify.client.ShopifyReadyProductVideo
import com.graphql.client.shopify.generated.enums.MediaContentType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val SHOPIFY_CDN_HOST = "cdn.shopify.com"
private val IMPORTABLE_MIME_TYPES = setOf("video/mp4", "video/quicktime")
private val IMPORTABLE_FILE_EXTENSIONS = setOf("mp4", "mov")
private val VIDEO_GID_REGEX = Regex("^gid://shopify/Video/(\\d+)$")

internal object ShopifyProductVideoSelector {
    data class Limits(
        val maxFileSizeBytes: Long,
        val minDurationMs: Int,
        val maxDurationMs: Int,
    )

    data class SelectedVideo(
        val shopifyMediaId: String,
        val sourceUrl: String,
        val fileSizeBytes: Long,
    )

    enum class RejectionReason {
        NO_READY_HOSTED_VIDEO,
        EXTERNAL_VIDEO,
        NO_ORIGINAL_SOURCE,
        UNSUPPORTED_SOURCE_URL,
        UNSUPPORTED_FORMAT,
        UNKNOWN_OR_OVERSIZED_FILE,
        DURATION_OUT_OF_RANGE,
        INVALID_MEDIA_ID,
    }

    sealed interface Selection {
        data class Selected(val video: SelectedVideo) : Selection
        data class Rejected(val reason: RejectionReason) : Selection
    }

    fun select(videos: List<ShopifyReadyProductVideo>, limits: Limits): Selection {
        if (videos.isEmpty()) {
            return Selection.Rejected(RejectionReason.NO_READY_HOSTED_VIDEO)
        }

        val hostedVideos = videos.filter { it.mediaContentType != MediaContentType.EXTERNAL_VIDEO }
        if (hostedVideos.isEmpty()) {
            return Selection.Rejected(RejectionReason.EXTERNAL_VIDEO)
        }

        val evaluations = hostedVideos.map { evaluate(it, limits) }
        return evaluations.firstOrNull { it is Selection.Selected } ?: evaluations.first()
    }

    private fun evaluate(video: ShopifyReadyProductVideo, limits: Limits): Selection {
        val mediaId = VIDEO_GID_REGEX.matchEntire(video.mediaGid)?.groupValues?.get(1)
            ?: return Selection.Rejected(RejectionReason.INVALID_MEDIA_ID)
        val source = video.originalSource
            ?: return Selection.Rejected(RejectionReason.NO_ORIGINAL_SOURCE)
        val url = source.url.toHttpUrlOrNull()
        val fileSize = source.fileSize?.toLong()

        return when {
            url == null || !isShopifyCdnUrl(url) -> Selection.Rejected(RejectionReason.UNSUPPORTED_SOURCE_URL)
            !isImportableFormat(source.mimeType, url) -> Selection.Rejected(RejectionReason.UNSUPPORTED_FORMAT)
            fileSize == null || fileSize <= 0 || fileSize > limits.maxFileSizeBytes ->
                Selection.Rejected(RejectionReason.UNKNOWN_OR_OVERSIZED_FILE)
            !isSaneDuration(video.durationMs, limits) -> Selection.Rejected(RejectionReason.DURATION_OUT_OF_RANGE)
            else -> Selection.Selected(
                SelectedVideo(
                    shopifyMediaId = mediaId,
                    sourceUrl = source.url,
                    fileSizeBytes = fileSize,
                ),
            )
        }
    }

    private fun isShopifyCdnUrl(url: HttpUrl): Boolean {
        return url.isHttps && url.host == SHOPIFY_CDN_HOST
    }

    private fun isImportableFormat(mimeType: String, url: HttpUrl): Boolean {
        val extension = url.encodedPath.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return mimeType.lowercase() in IMPORTABLE_MIME_TYPES && extension in IMPORTABLE_FILE_EXTENSIONS
    }

    private fun isSaneDuration(durationMs: Int?, limits: Limits): Boolean {
        return durationMs != null && durationMs in limits.minDurationMs..limits.maxDurationMs
    }
}
