package com.faire.layout_compiler.product_tiles.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.EnrichmentProductVariationData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_listing_quality.suggestion.LayoutListingQualitySuggestionFetcher
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductBuilder.Companion.randomImageUrl
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Image
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RpcEnrichmentProductProducerMigrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var rpcEnrichmentProductProducer: RpcEnrichmentProductProducer

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var layoutListingQualitySuggestionFetcher: LayoutListingQualitySuggestionFetcher

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `produces applies decorator when suggestions exist`() {
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.V5))
        val heroImageToken = testSetupHelper.createImage(type = Image.Type.HERO).token!!
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = heroImageToken,
                    type = Image.Type.HERO,
                    url = randomImageUrl(),
                ),
            ),
        )
        val suggestedImage = Image(
            token = testSetupHelper.createImage().token,
            url = randomImageUrl(),
        )

        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImageToken.toToken<IMAGE>(),
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V5,
            brandToken = brand.token,
        )

        val productForEnrichment = createProduct(token = product.token)
        val layoutProduct = testSetupHelper.getLayoutProduct(product)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        retailer.inSession {
            val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(product.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            ).mapValues { it.value.toApplicableForTest() }

            val enrichedProducts = rpcEnrichmentProductProducer.produces(
                layoutProducts = listOf(layoutProduct),
                products = listOf(productForEnrichment),
                optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
                productContentSuggestions = productContentSuggestions,
                productTileImageOrientationDetail = null,
                tileVideoUrls = ProductTileVideoUrls(mapOf()),
            )

            assertThat(enrichedProducts).hasSize(1)
            with(enrichedProducts[0]) {
                assertThat(bestImage!!.token).isEqualTo(suggestedImage.token)
                assertThat(suggestedHeroImage).isNull()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `produces sets suggestedHeroImage to null`() {
        val product = testSetupHelper.createProductForBrand(brand.token)
        val productForEnrichment = createProduct(token = product.token)
        val layoutProduct = testSetupHelper.getLayoutProduct(product)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        val enrichedProducts = rpcEnrichmentProductProducer.produces(
            layoutProducts = listOf(layoutProduct),
            products = listOf(productForEnrichment),
            optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        assertThat(enrichedProducts).hasSize(1)
        assertThat(enrichedProducts[0].suggestedHeroImage).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `produces handles products without suggestions`() {
        val product = testSetupHelper.createProductForBrand(brand.token)
        val productForEnrichment = createProduct(token = product.token)
        val layoutProduct = testSetupHelper.getLayoutProduct(product)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        val enrichedProducts = rpcEnrichmentProductProducer.produces(
            layoutProducts = listOf(layoutProduct),
            products = listOf(productForEnrichment),
            optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        assertThat(enrichedProducts).hasSize(1)
        assertThat(enrichedProducts[0].bestImage).isNotNull()
        assertThat(enrichedProducts[0].suggestedHeroImage).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `produces handles empty suggestions map`() {
        val product = testSetupHelper.createProductForBrand(brand.token)
        val productForEnrichment = createProduct(token = product.token)
        val layoutProduct = testSetupHelper.getLayoutProduct(product)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        val enrichedProducts = rpcEnrichmentProductProducer.produces(
            layoutProducts = listOf(layoutProduct),
            products = listOf(productForEnrichment),
            optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        assertThat(enrichedProducts).hasSize(1)
        assertThat(enrichedProducts[0].bestImage).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `produces preserves product ordering`() {
        val product1 = testSetupHelper.createProductForBrand(brand.token)
        val product2 = testSetupHelper.createProductForBrand(brand.token)
        val productForEnrichment1 = createProduct(token = product1.token, impressionId = "imp1")
        val productForEnrichment2 = createProduct(token = product2.token, impressionId = "imp2")
        val layoutProduct1 = testSetupHelper.getLayoutProduct(product1)
        val layoutProduct2 = testSetupHelper.getLayoutProduct(product2)
        val swatchData = mapOf(
            product1.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
            product2.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        val enrichedProducts = rpcEnrichmentProductProducer.produces(
            layoutProducts = listOf(layoutProduct1, layoutProduct2),
            products = listOf(productForEnrichment1, productForEnrichment2),
            optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
            productContentSuggestions = mapOf(),
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )

        assertThat(enrichedProducts).hasSize(2)
        assertThat(enrichedProducts[0].impressionId).isEqualTo("imp1")
        assertThat(enrichedProducts[1].impressionId).isEqualTo("imp2")
    }

    private fun createProduct(
        token: Token<PRODUCT>,
        isPromoted: Boolean = false,
        promotedTypeList: PromotedTypeList = PromotedTypeList(promotedTypes = listOf()),
        impressionId: String? = null,
    ): ProductForEnrichment {
        val rpcProduct = RpcProductProto(
            token = token.id,
            isPromoted = isPromoted,
            promotedTypeList = promotedTypeList,
            productCandidateId = impressionId,
        )
        return ProductForEnrichment.fromProto(rpcProduct)
    }
}
