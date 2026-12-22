package com.faire.shop_integration.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.backfill.ShopifyProductVideoSelector.RejectionReason
import com.faire.shop_integration.backfill.ShopifyProductVideoSelector.Selection
import com.faire.shop_integration.syncpos.shopify.client.ShopifyReadyProductVideo
import com.faire.shop_integration.syncpos.shopify.client.ShopifyVideoSource
import com.graphql.client.shopify.generated.enums.MediaContentType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.VIDEOS)
internal class ShopifyProductVideoSelectorTest {
    private val limits = ShopifyProductVideoSelector.Limits(
        maxFileSizeBytes = 1_000_000L,
        minDurationMs = 1_000,
        maxDurationMs = 60_000,
    )

    @Test
    fun `selects the first valid video by position`() {
        val first = video(mediaId = 1, url = "https://cdn.shopify.com/videos/c/o/v/first.mp4")
        val second = video(mediaId = 2, url = "https://cdn.shopify.com/videos/c/o/v/second.mp4")

        val selection = ShopifyProductVideoSelector.select(listOf(first, second), limits)

        assertThat(selection).isEqualTo(
            Selection.Selected(
                ShopifyProductVideoSelector.SelectedVideo(
                    shopifyMediaId = "1",
                    sourceUrl = "https://cdn.shopify.com/videos/c/o/v/first.mp4",
                    fileSizeBytes = 500_000L,
                ),
            ),
        )
    }

    @Test
    fun `skips an invalid first video and selects a later valid one`() {
        val tooBig = video(mediaId = 1, fileSize = 2_000_000)
        val valid = video(mediaId = 2)

        val selection = ShopifyProductVideoSelector.select(listOf(tooBig, valid), limits)

        assertThat((selection as Selection.Selected).video.shopifyMediaId).isEqualTo("2")
    }

    @Test
    fun `accepts quicktime mov files`() {
        val mov = video(
            mediaId = 1,
            url = "https://cdn.shopify.com/videos/c/o/v/clip.MOV",
            mimeType = "video/quicktime",
        )

        assertThat(ShopifyProductVideoSelector.select(listOf(mov), limits)).isInstanceOf(Selection.Selected::class.java)
    }

    @Test
    fun `rejects when there are no videos`() {
        assertRejected(listOf(), RejectionReason.NO_READY_HOSTED_VIDEO)
    }

    @Test
    fun `rejects a video without an original source`() {
        assertRejected(listOf(video(mediaId = 1, source = null)), RejectionReason.NO_ORIGINAL_SOURCE)
    }

    @Test
    fun `rejects a source that is not served over https from the shopify cdn`() {
        assertRejected(
            listOf(video(mediaId = 1, url = "http://cdn.shopify.com/videos/c/o/v/a.mp4")),
            RejectionReason.UNSUPPORTED_SOURCE_URL,
        )
        assertRejected(
            listOf(video(mediaId = 1, url = "https://example.com/a.mp4")),
            RejectionReason.UNSUPPORTED_SOURCE_URL,
        )
        assertRejected(
            listOf(video(mediaId = 1, url = "https://cdn.shopify.com.evil.example/a.mp4")),
            RejectionReason.UNSUPPORTED_SOURCE_URL,
        )
        assertRejected(listOf(video(mediaId = 1, url = "not a url")), RejectionReason.UNSUPPORTED_SOURCE_URL)
    }

    @Test
    fun `rejects unsupported formats`() {
        assertRejected(
            listOf(video(mediaId = 1, mimeType = "video/webm")),
            RejectionReason.UNSUPPORTED_FORMAT,
        )
        assertRejected(
            listOf(video(mediaId = 1, url = "https://cdn.shopify.com/videos/c/o/v/a.webm")),
            RejectionReason.UNSUPPORTED_FORMAT,
        )
    }

    @Test
    fun `rejects an unknown, empty or oversized file`() {
        assertRejected(listOf(video(mediaId = 1, fileSize = null)), RejectionReason.UNKNOWN_OR_OVERSIZED_FILE)
        assertRejected(listOf(video(mediaId = 1, fileSize = 0)), RejectionReason.UNKNOWN_OR_OVERSIZED_FILE)
        assertRejected(listOf(video(mediaId = 1, fileSize = 1_000_001)), RejectionReason.UNKNOWN_OR_OVERSIZED_FILE)
    }

    @Test
    fun `accepts a file exactly at the size limit`() {
        val atLimit = video(mediaId = 1, fileSize = 1_000_000)

        assertThat(ShopifyProductVideoSelector.select(listOf(atLimit), limits)).isInstanceOf(Selection.Selected::class.java)
    }

    @Test
    fun `rejects a duration outside the allowed range`() {
        assertRejected(listOf(video(mediaId = 1, durationMs = null)), RejectionReason.DURATION_OUT_OF_RANGE)
        assertRejected(listOf(video(mediaId = 1, durationMs = 999)), RejectionReason.DURATION_OUT_OF_RANGE)
        assertRejected(listOf(video(mediaId = 1, durationMs = 60_001)), RejectionReason.DURATION_OUT_OF_RANGE)
    }

    @Test
    fun `rejects a media id that is not a Video gid`() {
        assertRejected(listOf(video(mediaId = 1, gid = "gid://shopify/MediaImage/1")), RejectionReason.INVALID_MEDIA_ID)
        assertRejected(listOf(video(mediaId = 1, gid = "gid://shopify/Video/abc")), RejectionReason.INVALID_MEDIA_ID)
    }

    @Test
    fun `reports the rejection reason of the first video when none is valid`() {
        val noSource = video(mediaId = 1, source = null)
        val tooBig = video(mediaId = 2, fileSize = 2_000_000)

        assertRejected(listOf(noSource, tooBig), RejectionReason.NO_ORIGINAL_SOURCE)
    }

    @Test
    fun `rejects a product that only has external videos`() {
        assertRejected(listOf(externalVideo(mediaId = 1)), RejectionReason.EXTERNAL_VIDEO)
    }

    @Test
    fun `selects a hosted video even when an external video comes first`() {
        val selection = ShopifyProductVideoSelector.select(
            listOf(externalVideo(mediaId = 1), video(mediaId = 2)),
            limits,
        )

        assertThat(selection).isEqualTo(
            Selection.Selected(
                ShopifyProductVideoSelector.SelectedVideo(
                    shopifyMediaId = "2",
                    sourceUrl = "https://cdn.shopify.com/videos/c/o/v/2.mp4",
                    fileSizeBytes = 500_000L,
                ),
            ),
        )
    }

    @Test
    fun `reports the hosted rejection reason when a hosted video is invalid and an external video exists`() {
        assertRejected(
            listOf(externalVideo(mediaId = 1), video(mediaId = 2, source = null)),
            RejectionReason.NO_ORIGINAL_SOURCE,
        )
    }

    private fun externalVideo(mediaId: Long): ShopifyReadyProductVideo {
        return video(mediaId = mediaId).copy(mediaContentType = MediaContentType.EXTERNAL_VIDEO)
    }

    private fun assertRejected(videos: List<ShopifyReadyProductVideo>, reason: RejectionReason) {
        assertThat(ShopifyProductVideoSelector.select(videos, limits)).isEqualTo(Selection.Rejected(reason))
    }

    private fun video(
        mediaId: Long,
        gid: String = "gid://shopify/Video/$mediaId",
        url: String = "https://cdn.shopify.com/videos/c/o/v/$mediaId.mp4",
        mimeType: String = "video/mp4",
        fileSize: Int? = 500_000,
        durationMs: Int? = 10_000,
        source: ShopifyVideoSource? = ShopifyVideoSource(
            url = url,
            mimeType = mimeType,
            format = "mp4",
            width = 1280,
            height = 720,
            fileSize = fileSize,
        ),
    ): ShopifyReadyProductVideo {
        return ShopifyReadyProductVideo(
            productId = 1L,
            mediaGid = gid,
            durationMs = durationMs,
            mediaContentType = MediaContentType.VIDEO,
            originalSource = source,
            sources = listOf(),
        )
    }
}
