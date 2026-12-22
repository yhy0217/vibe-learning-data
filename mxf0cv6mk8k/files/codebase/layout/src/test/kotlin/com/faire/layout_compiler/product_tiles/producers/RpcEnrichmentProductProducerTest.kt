package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.enrichment.products.EnrichmentProduct
import com.faire.enrichment.products.EnrichmentProductVariationData
import com.faire.enrichment.products.listing_quality.suggestion.EnrichmentProductExperimentationDecorator
import com.faire.enrichment.products.producers.ProductTileImageOrientationProducer
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutServiceSetting.ADS_SLIDESHOW_SLIDE_DURATION_MS
import com.faire.layout.ProductForEnrichment
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_SLIDESHOW
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.data.Product
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val IMPRESSION_ID = "test-impression-id"
private const val SECOND_IMPRESSION_ID = "test-second-impression-id"
private const val GENERATED_IMPRESSION_ID = "generated-impression-id"
private const val IMAGE_URL = "https://cdn.faire.com/products/images/i_test"
private const val VIDEO_URL = "https://cdn.faire.com/v_test.m3u8"
private const val EXPECTED_ENRICHED_PRODUCT_COUNT = 2
private const val SLIDE_DURATION_MS = 2000
private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val SECOND_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val CURRENT_TIME = DateTime.parse("2024-01-01T00:00:00.000Z")

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RpcEnrichmentProductProducerTest {
    private val clock = mockk<Clock> {
        every { currentDateTime() } returns CURRENT_TIME
    }
    private val impressionsRecorder = mockk<ImpressionsRecorder> {
        every { generateImpressionId() } returns GENERATED_IMPRESSION_ID
    }
    private val productExperimentationLayoutDecorator = mockk<EnrichmentProductExperimentationDecorator> {
        every { decorate(any(), any(), any()) } answers { firstArg<List<EnrichmentProduct>>() }
    }
    private val settings = mockk<Settings> {
        every { get(ADS_SLIDESHOW_SLIDE_DURATION_MS) } returns SLIDE_DURATION_MS
    }
    private val producer = RpcEnrichmentProductProducer(
        clock = clock,
        impressionsRecorder = impressionsRecorder,
        productExperimentationLayoutDecorator = productExperimentationLayoutDecorator,
        settings = settings,
    )

    @Test
    fun `ProductForEnrichment info is captured in EnrichmentProduct`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(
                createProduct(
                    isPromoted = true,
                    promotedBy = listOf(Product.PromotedType.ADS),
                    impressionId = IMPRESSION_ID,
                ),
            ),
        )

        with(enrichedProduct) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(impressionId).isEqualTo(IMPRESSION_ID)
        }
    }

    @Test
    fun `generates impression id when ProductForEnrichment does not provide one`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct(impressionId = null)),
        )

        assertThat(enrichedProduct.impressionId).isEqualTo(GENERATED_IMPRESSION_ID)
    }

    @Test
    fun `bestImage optimizedUrl is set to 3x4 when imageOrientation is PORTRAIT`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct(images = listOf(Image(url = IMAGE_URL)))),
            products = listOf(createProduct(impressionId = IMPRESSION_ID)),
            productTileImageOrientationDetail = ProductTileImageOrientationProducer.ProductTileImageOrientationDetail(
                imageOrientation = LeanProductTile.ImageOrientation.PORTRAIT,
            ),
        )

        with(enrichedProduct.bestImage!!) {
            assertThat(url).isEqualTo(IMAGE_URL)
            assertThat(optimizedUrl).isNotNull()
        }
    }

    @Test
    fun `ProductForEnrichment ordering is preserved in producer`() {
        val enrichedProducts = producer.produces(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(
                createProduct(
                    isPromoted = true,
                    promotedBy = listOf(Product.PromotedType.ADS),
                    impressionId = IMPRESSION_ID,
                ),
                createProduct(
                    isPromoted = false,
                    impressionId = SECOND_IMPRESSION_ID,
                ),
            ),
            optionCountByVariationTypeAndSwatchPreviewImages = variationDataByProductToken(),
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        assertThat(enrichedProducts).hasSize(EXPECTED_ENRICHED_PRODUCT_COUNT)
        with(enrichedProducts.first()) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(impressionId).isEqualTo(IMPRESSION_ID)
        }
        with(enrichedProducts.last()) {
            assertThat(isPromoted).isFalse()
            assertThat(promotedBy).isEmpty()
            assertThat(impressionId).isEqualTo(SECOND_IMPRESSION_ID)
        }
    }

    @Test
    fun `ProductForEnrichment is skipped if it does not exist in layout`() {
        val enrichedProducts = producer.produces(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(
                createProduct(
                    isPromoted = true,
                    promotedBy = listOf(Product.PromotedType.ADS),
                    impressionId = IMPRESSION_ID,
                ),
                createProduct(
                    token = SECOND_PRODUCT_TOKEN,
                    isPromoted = false,
                    impressionId = SECOND_IMPRESSION_ID,
                ),
            ),
            optionCountByVariationTypeAndSwatchPreviewImages = variationDataByProductToken(),
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        with(enrichedProducts.single()) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(impressionId).isEqualTo(IMPRESSION_ID)
        }
    }

    @Test
    fun `tile video url is captured in EnrichmentProduct`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct(mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO))),
            tileVideoUrls = ProductTileVideoUrls(mapOf(PRODUCT_TOKEN to VIDEO_URL)),
        )

        assertThat(enrichedProduct.tileVideoUrl).isEqualTo(VIDEO_URL)
    }

    @Test
    fun `slideshow with the configured slide duration is captured in EnrichmentProduct`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct(mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_SLIDESHOW))),
        )

        assertThat(enrichedProduct.slideshow?.slideDurationMillis).isEqualTo(SLIDE_DURATION_MS)
    }

    @Test
    fun `slideshow is absent for a candidate without the slideshow override`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct(mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO))),
        )

        assertThat(enrichedProduct.slideshow).isNull()
    }

    @Test
    fun `tile video url is absent for a product with no resolved video`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct(mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO))),
            tileVideoUrls = ProductTileVideoUrls(mapOf(SECOND_PRODUCT_TOKEN to VIDEO_URL)),
        )

        assertThat(enrichedProduct.tileVideoUrl).isNull()
    }

    @Test
    fun `tile video url is absent for a candidate without the video override even if its token has a resolved video`() {
        val enrichedProduct = getEnrichedProduct(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(createProduct()),
            tileVideoUrls = ProductTileVideoUrls(mapOf(PRODUCT_TOKEN to VIDEO_URL)),
        )

        assertThat(enrichedProduct.tileVideoUrl).isNull()
    }

    @Test
    fun `only the candidate marked with the video override gets the tile video url`() {
        val enrichedProducts = producer.produces(
            layoutProducts = listOf(createLayoutProduct()),
            products = listOf(
                createProduct(
                    isPromoted = true,
                    promotedBy = listOf(Product.PromotedType.ADS),
                    impressionId = IMPRESSION_ID,
                    mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO),
                ),
                createProduct(
                    isPromoted = false,
                    impressionId = SECOND_IMPRESSION_ID,
                ),
            ),
            optionCountByVariationTypeAndSwatchPreviewImages = variationDataByProductToken(),
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf(PRODUCT_TOKEN to VIDEO_URL)),
        )

        assertThat(enrichedProducts).hasSize(EXPECTED_ENRICHED_PRODUCT_COUNT)
        val promotedProduct = enrichedProducts.single { it.impressionId == IMPRESSION_ID }
        val organicProduct = enrichedProducts.single { it.impressionId == SECOND_IMPRESSION_ID }
        assertThat(promotedProduct.tileVideoUrl).isEqualTo(VIDEO_URL)
        assertThat(organicProduct.tileVideoUrl).isNull()
    }

    private fun getEnrichedProduct(
        layoutProducts: List<LayoutProduct>,
        products: List<ProductForEnrichment>,
        productContentSuggestions: Map<Token<PRODUCT>, ApplicableProductContentSuggestion> = mapOf(),
        productTileImageOrientationDetail: ProductTileImageOrientationProducer.ProductTileImageOrientationDetail? = null,
        tileVideoUrls: ProductTileVideoUrls = ProductTileVideoUrls(mapOf()),
    ): EnrichmentProduct {
        val enrichedProducts = producer.produces(
            layoutProducts = layoutProducts,
            products = products,
            optionCountByVariationTypeAndSwatchPreviewImages = variationDataByProductToken(),
            productContentSuggestions = productContentSuggestions,
            productTileImageOrientationDetail = productTileImageOrientationDetail,
            tileVideoUrls = tileVideoUrls,
        )
        assertThat(enrichedProducts).hasSize(1)
        return enrichedProducts.single()
    }

    private fun createLayoutProduct(
        token: Token<PRODUCT> = PRODUCT_TOKEN,
        images: List<Image> = listOf(Image(url = IMAGE_URL)),
    ): LayoutProduct {
        return LayoutProduct(
            token = token.id,
            brandToken = BRAND_TOKEN.id,
            images = images,
            firstPurchasableAt = CURRENT_TIME.minusDays(1).millis,
        )
    }

    private fun createProduct(
        token: Token<PRODUCT> = PRODUCT_TOKEN,
        isPromoted: Boolean = false,
        promotedBy: List<Product.PromotedType> = listOf(),
        impressionId: String? = IMPRESSION_ID,
        mediaAssetOverride: MediaAssetOverride? = null,
    ): ProductForEnrichment {
        return ProductForEnrichment(
            token = token,
            promotedBy = promotedBy,
            isPromoted = isPromoted,
            impressionId = impressionId,
            mediaAssetOverride = mediaAssetOverride,
        )
    }

    private fun variationDataByProductToken(): Map<Token<PRODUCT>, EnrichmentProductVariationData> {
        return mapOf(
            PRODUCT_TOKEN to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )
    }
}
