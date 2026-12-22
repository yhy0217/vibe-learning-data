package com.faire.layout.product_videos

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product.ProductTileVideoFetcher
import com.faire.proto.data.Video
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CREATED_AT = DateTime.parse("2026-07-01T00:00:00Z")
private val OLDER_UPDATED_AT = DateTime.parse("2026-07-02T00:00:00Z")
private val NEWER_UPDATED_AT = DateTime.parse("2026-07-05T00:00:00Z")

private fun hlsUrl(videoToken: String): String = "https://cdn.faire.com/$videoToken.m3u8"

/**
 * Covers which video a product tile resolves to. Events are only the seeding mechanism here; the invalidation
 * [com.faire.layout.replication.ProductVideoEventConsumer] drives is covered by that consumer's own test.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileVideoFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productTileVideoFetcher: ProductTileVideoFetcher

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
    }

    @Test
    fun `resolves the latest published video of a product`() {
        publish(videoToken = "v_old", updatedAt = OLDER_UPDATED_AT)
        publish(videoToken = "v_new", updatedAt = NEWER_UPDATED_AT)

        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken)))
            .containsExactly(entry(productToken, hlsUrl("v_new")))
    }

    @Test
    fun `falls back to an older video when the latest one has no url`() {
        publish(videoToken = "v_playable", updatedAt = OLDER_UPDATED_AT)
        publish(videoToken = "v_no_url", updatedAt = NEWER_UPDATED_AT, url = null)

        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken)))
            .containsExactly(entry(productToken, hlsUrl("v_playable")))
    }

    @Test
    fun `ignores unpublished and deleted videos`() {
        publish(videoToken = "v_processing", state = "PROCESSING")
        publish(videoToken = "v_deleted", isDeleted = true)

        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken))).isEmpty()
    }

    @Test
    fun `resolves no video for a product that has none`() {
        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken))).isEmpty()
        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken))).isEmpty()
    }

    @Test
    fun `resolves videos for several products in one read`() {
        val otherProductToken = testSetupHelper.createProductForBrand(brandToken).token
        publish(videoToken = "v_first")
        publish(videoToken = "v_second", productToken = otherProductToken)

        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken, otherProductToken)))
            .containsOnly(
                entry(productToken, hlsUrl("v_first")),
                entry(otherProductToken, hlsUrl("v_second")),
            )
    }

    private fun publish(
        videoToken: String,
        productToken: Token<PRODUCT> = this.productToken,
        state: String = "PUBLISHED",
        isDeleted: Boolean = false,
        updatedAt: DateTime = NEWER_UPDATED_AT,
        url: String? = hlsUrl(videoToken),
    ) {
        eventBus.simulatePublish(
            ProductVideoEvent(
                token = "pv_$videoToken".toToken<PRODUCT_VIDEO>(),
                version = 1L,
                videoId = 1L,
                productToken = productToken,
                brandToken = brandToken,
                state = state,
                isDeleted = isDeleted,
                createdAt = CREATED_AT,
                updatedAt = updatedAt,
                firstPublishedAt = updatedAt,
                video = Video(token = videoToken, url = url, state = Video.State.PROCESSED),
            ),
        )
    }
}
