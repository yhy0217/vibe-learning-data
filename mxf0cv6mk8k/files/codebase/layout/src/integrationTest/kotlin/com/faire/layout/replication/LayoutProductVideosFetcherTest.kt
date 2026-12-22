package com.faire.layout.replication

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
import com.faire.layout.product.LayoutProductVideosFetcher
import com.faire.proto.data.Image
import com.faire.proto.data.Video
import com.faire.proto.video.ProductVideo
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CREATED_AT = DateTime.parse("2026-07-01T00:00:00Z")
private val UPDATED_AT = DateTime.parse("2026-07-02T00:00:00Z")
private val FIRST_PUBLISHED_AT = DateTime.parse("2026-07-03T00:00:00Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class LayoutProductVideosFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productVideosFetcher: LayoutProductVideosFetcher

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
    }

    @Test
    fun `returns published videos mapped to protos for a product`() {
        val videoToken = "pv_published".toToken<PRODUCT_VIDEO>()
        eventBus.simulatePublish(
            ProductVideoEvent(
                token = videoToken,
                version = 1L,
                videoId = 42L,
                productToken = productToken,
                brandToken = brandToken,
                state = "PUBLISHED",
                isDeleted = false,
                createdAt = CREATED_AT,
                updatedAt = UPDATED_AT,
                firstPublishedAt = FIRST_PUBLISHED_AT,
                video = Video(
                    token = "v_published",
                    url = "https://cdn.faire.com/v_published.mp4",
                    durationMillis = 12_000L,
                    state = Video.State.PROCESSED,
                    originalFileName = "original.mov",
                    transcodingProgressPercentage = 100L,
                    thumbnailImage = Image(token = "img_thumb", url = "https://cdn.faire.com/img_thumb.jpg"),
                ),
            ),
        )

        val videos = productVideosFetcher.getPublishedForProduct(productToken)

        assertThat(videos).hasSize(1)
        val expectedProductTokenId = productToken.id
        val expectedBrandTokenId = brandToken.id
        with(videos.single()) {
            assertThat(token).isEqualTo(videoToken.id)
            assertThat(productToken).isEqualTo(expectedProductTokenId)
            assertThat(brandToken).isEqualTo(expectedBrandTokenId)
            assertThat(state).isEqualTo(ProductVideo.State.PUBLISHED)
            assertThat(createdAt).isEqualTo(CREATED_AT.millis)
            assertThat(updatedAt).isEqualTo(UPDATED_AT.millis)
            assertThat(firstPublishedAt).isEqualTo(FIRST_PUBLISHED_AT.millis)
            val videoDetails = video!!
            assertThat(videoDetails.token).isEqualTo("v_published")
            assertThat(videoDetails.url).isEqualTo("https://cdn.faire.com/v_published.mp4")
            assertThat(videoDetails.durationMillis).isEqualTo(12_000L)
            assertThat(videoDetails.state).isEqualTo(Video.State.PROCESSED)
            assertThat(videoDetails.originalFileName).isEqualTo("original.mov")
            assertThat(videoDetails.transcodingProgressPercentage).isEqualTo(100L)
            assertThat(videoDetails.thumbnailImage!!.url).isEqualTo("https://cdn.faire.com/img_thumb.jpg")
        }
    }
}
