package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.ADS_SLIDESHOW_SLIDE_DURATION_MS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileVideoUrls
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.settings.Settings
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val VIDEO_URL = "https://cdn.faire.com/v_test.m3u8"
private const val SLIDE_DURATION_MS = 2000

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileMediaOverridesProducerTest {
    private val settings = mockk<Settings> {
        every { get(ADS_SLIDESHOW_SLIDE_DURATION_MS) } returns SLIDE_DURATION_MS
    }
    private val producer = ProductTileMediaOverridesProducer(settings)

    private val productToken = Token.generate<PRODUCT>()
    private val hero = ProductTileData.Image(url = "https://cdn.faire.com/hero")
    private val images = mapOf(
        productToken to ProductTileImages(listOf(hero), hero, selectedProductOptionToken = null),
    )

    @Test
    @Requirement("TILEENRICH-12")
    fun `video product gets the video with the hero as poster`() {
        val result = produce(MediaAssetFormat.AUTOPLAY_VIDEO, videoUrls = mapOf(productToken to VIDEO_URL))

        assertThat(result.getValue(productToken)).isEqualTo(
            ProductTileNonImageMedia(bestVideo = ProductTileData.Video(url = VIDEO_URL, thumbnail = hero)),
        )
    }

    @Test
    @Requirement("TILEENRICH-19")
    fun `video product without a playable url falls back to the static image`() {
        assertThat(produce(MediaAssetFormat.AUTOPLAY_VIDEO, videoUrls = mapOf())).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-12")
    fun `slideshow product gets the configured slide duration`() {
        val result = produce(MediaAssetFormat.AUTOPLAY_SLIDESHOW, videoUrls = mapOf())

        assertThat(result.getValue(productToken)).isEqualTo(
            ProductTileNonImageMedia(
                slideshow = RenderableProductTileMediaSection.Slideshow(slideDurationMillis = SLIDE_DURATION_MS),
            ),
        )
    }

    @Test
    @Requirement("TILEENRICH-12")
    fun `static image and unmarked products get no override even with a resolved video`() {
        assertThat(produce(MediaAssetFormat.STATIC_IMAGE, videoUrls = mapOf(productToken to VIDEO_URL))).isEmpty()
        assertThat(produce(format = null, videoUrls = mapOf(productToken to VIDEO_URL))).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-12")
    fun `the first marked candidate of a product decides`() {
        val result = producer.produces(
            pageProducts = listOf(
                ProductForEnrichment(token = productToken),
                ProductForEnrichment(token = productToken, mediaAssetOverride = override(MediaAssetFormat.AUTOPLAY_VIDEO)),
                ProductForEnrichment(token = productToken, mediaAssetOverride = override(MediaAssetFormat.AUTOPLAY_SLIDESHOW)),
            ),
            tileVideoUrls = ProductTileVideoUrls(mapOf(productToken to VIDEO_URL)),
            imagesByProductToken = images,
        )

        assertThat(result.getValue(productToken).bestVideo?.url).isEqualTo(VIDEO_URL)
        assertThat(result.getValue(productToken).slideshow).isNull()
    }

    private fun override(format: MediaAssetFormat): MediaAssetOverride = MediaAssetOverride(format = format)

    private fun produce(
        format: MediaAssetFormat?,
        videoUrls: Map<Token<PRODUCT>, String>,
    ): Map<Token<PRODUCT>, ProductTileNonImageMedia> {
        return producer.produces(
            pageProducts = listOf(
                ProductForEnrichment(token = productToken, mediaAssetOverride = format?.let { override(it) }),
            ),
            tileVideoUrls = ProductTileVideoUrls(videoUrls),
            imagesByProductToken = images,
        )
    }
}
