package com.faire.layout_compiler.product_tiles.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.product_listing_quality.createHeroImageCropSuggestions
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.EnrichmentProduct
import com.faire.enrichment.products.EnrichmentProductVariationData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_listing_quality.suggestion.LayoutListingQualitySuggestionFetcher
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductBuilder.Companion.randomImageUrl
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Image
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.FOCUS_V2
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class RpcEnrichmentProductProducerListingQualityTest {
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

    private lateinit var brand: BrandEvent
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `enriched product should contains suggested image with correct tagging transformation`() {
        // Arrange
        productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(FOCUS_V2))
        val suggestedCropTag =
            "suggested_image_crop_1x1: {\"height\":1946,\"width\":1946,\"x\":480,\"y\":628,\"model_version\":\"$FOCUS_V2\"}"
        val expectedAutoCropTag = // Transformed from suggested crop tag
            "auto_image_crop_1x1: {\"height\":1946,\"width\":1946,\"x\":480,\"y\":628,\"model_version\":\"$FOCUS_V2\"}"
        // The FOCUS path in applyHeroSuggestion() requires focusImage.url == currentImage.url
        val productImageUrl = randomImageUrl()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = "i_3dbn6u6rcv",
                    type = Image.Type.HERO,
                    url = productImageUrl,
                ),
            ),
        )
        val suggestedImage = Image(
            token = testSetupHelper.createImage().token,
            url = productImageUrl,
            tags = listOf(suggestedCropTag),
        )

        // Create hero image CROP suggestion in database
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = suggestedImage,
            modelVersion = FOCUS_V2,
            brandToken = brand.token,
        )

        val productForEnrichment = createProduct(token = product.token)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        // Act & Assert - retailer session required for getAllExperiments()
        retailer.inSession {
            // Fetch suggestions via getSuggestions() which populates heroImage (required by instance decorate())
            val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(product.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            ).mapValues { it.value.toApplicableForTest() }

            with(getEnrichedProduct(product, listOf(productForEnrichment), swatchData, productContentSuggestions)) {
                assertThat(token).isEqualTo(product.token)
                assertThat(brandToken).isEqualTo(product.brandToken)
                assertThat(productState).isEqualTo(product.state)
                assertThat(bestImage?.tags)
                    .contains(suggestedCropTag, expectedAutoCropTag)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `enriched product should use suggested hero image when HIS experimentation enabled`() {
        // Arrange
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.V5))
        val heroImageToken = "i_herotesttoken1"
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

        // Create hero image SWAP suggestion in database
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = heroImageToken.toToken<IMAGE>(),
            suggestedImage = suggestedImage,
            modelVersion = ModelVersion.V5,
            brandToken = brand.token,
        )

        val productForEnrichment = createProduct(token = product.token)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        // Act & Assert - retailer session required for getAllExperiments()
        retailer.inSession {
            // Fetch suggestions via getSuggestions() which populates heroImage (required by instance decorate())
            val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(product.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            ).mapValues { it.value.toApplicableForTest() }

            with(getEnrichedProduct(product, listOf(productForEnrichment), swatchData, productContentSuggestions)) {
                assertThat(token).isEqualTo(product.token)
                assertThat(brandToken).isEqualTo(product.brandToken)
                assertThat(productState).isEqualTo(product.state)
                // Should replace bestImage with suggested image since HIS V5 experiment is enabled
                assertThat(bestImage?.token).isEqualTo(suggestedImage.token)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `enriched product should not apply tagging transformation when suggested crop model version not matching`() {
        // Arrange - create a suggestion with a model version that doesn't match the active experiment (FOCUS_V2)
        val otherModelVersion = ModelVersion.V3
        val suggestedCropTag =
            "suggested_image_crop_1x1: {\"height\":1946,\"width\":1946,\"x\":480,\"y\":628,\"model_version\":\"$otherModelVersion\"}"
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = "i_3dbn6u6rcv",
                    type = Image.Type.HERO,
                    url = randomImageUrl(),
                ),
            ),
        )
        val suggestedImage = Image(
            token = testSetupHelper.createImage().token,
            url = randomImageUrl(),
            tags = listOf(suggestedCropTag),
        )

        // Create hero image suggestion in database with non-matching model version
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken<IMAGE>(),
            suggestedImage = suggestedImage,
            modelVersion = otherModelVersion,
            brandToken = brand.token,
        )

        val productForEnrichment = createProduct(token = product.token)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
            productTokens = listOf(product.token),
            suggestionTypes = setOf(ContentSuggestionType.HeroImage),
        ).mapValues { it.value.toApplicableForTest() }

        // Act & Assert
        with(getEnrichedProduct(product, listOf(productForEnrichment), swatchData, productContentSuggestions)) {
            assertThat(token).isEqualTo(product.token)
            assertThat(brandToken).isEqualTo(product.brandToken)
            assertThat(productState).isEqualTo(product.state)
            // Should use original image since no matching suggestion
            assertThat(bestImage?.token).isEqualTo("i_3dbn6u6rcv")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `enriched product should build optimizedUrl when corresponding tag is available`() {
        // Arrange
        productExperimentation.setupExperimentation(enableFocusModelVersions = listOf(FOCUS_V2))
        val randomUrl = randomImageUrl()
        val suggestedCropTag =
            """xp_fastly_1x1: {"preCrop":"776,776,x0,y0,safe","canvas":"100.0p,100.0p,offset-x0.0p,offset-y0.0p", "bgColor":"F1EBE6","modelVersion":"$FOCUS_V2"}"""
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = "i_3dbn6u6rcv",
                    type = Image.Type.HERO,
                    url = randomUrl,
                ),
            ),
        )
        val suggestedImage = Image(
            token = testSetupHelper.createImage().token,
            url = randomUrl,
            tags = listOf(suggestedCropTag),
        )

        // Create hero image CROP suggestion in database
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product.token,
            suggestedImage = suggestedImage,
            modelVersion = FOCUS_V2,
            brandToken = brand.token,
        )

        val productForEnrichment = createProduct(token = product.token)
        val swatchData = mapOf(
            product.token to EnrichmentProductVariationData(
                optionCountByVariationType = mapOf(),
                swatchPreviewImages = listOf(),
            ),
        )

        // Act & Assert - retailer session required for getAllExperiments()
        retailer.inSession {
            // Fetch suggestions via getSuggestions() which populates heroImage (required by instance decorate())
            val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(product.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            ).mapValues { it.value.toApplicableForTest() }

            with(getEnrichedProduct(product, listOf(productForEnrichment), swatchData, productContentSuggestions)) {
                assertThat(token).isEqualTo(product.token)
                assertThat(brandToken).isEqualTo(product.brandToken)
                assertThat(productState).isEqualTo(product.state)
                assertThat(bestImage?.optimizedUrl)
                    .contains("bg-color=F1EBE6")
                    .contains("canvas=100.0p,100.0p,offset-x0.0p,offset-y0.0p")
                    .contains("precrop=776,776,x0,y0,safe")
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `enriched products should apply correct XP to each product when multiple XPs are enabled`() {
        // Arrange - enable 4 XPs: HIS_V5_FINE + HIS_V5_BAD (2 HIS) and V4 + FOCUS_V2 (2 FOCUS)
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(ModelVersion.HIS_V5_FINE, ModelVersion.HIS_V5_BAD),
            enableFocusModelVersions = listOf(ModelVersion.V4, FOCUS_V2),
        )

        // Product 1: HIS_V5_FINE SWAP + V4 FOCUS CROP
        // The HIS-swapped image carries an xp_fastly tag for V4 so applyFocus(V4) can build optimizedUrl
        val heroImageToken1 = "i_hisprod00001"
        val focusTag1 =
            """xp_fastly_1x1: {"preCrop":"120,120,x0,y0,safe","canvas":"100.0p,100.0p,offset-x0.0p,offset-y0.0p","bgColor":"FFFFFF","modelVersion":"V4"}"""
        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = heroImageToken1,
                    type = Image.Type.HERO,
                    url = randomImageUrl(),
                ),
            ),
        )
        val suggestedHisImage1 = Image(
            token = testSetupHelper.createImage().token,
            url = randomImageUrl(),
            tags = listOf(focusTag1),
        )
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product1.token,
            currentImageToken = heroImageToken1.toToken<IMAGE>(),
            suggestedImage = suggestedHisImage1,
            modelVersion = ModelVersion.HIS_V5_FINE,
            brandToken = brand.token,
        )
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product1.token,
            suggestedImage = Image(token = testSetupHelper.createImage().token, url = randomImageUrl()),
            modelVersion = ModelVersion.V4,
            brandToken = brand.token,
        )

        // Product 2: HIS_V5_BAD SWAP + FOCUS_V2 FOCUS CROP
        // The HIS-swapped image carries an xp_fastly tag for FOCUS_V2 so applyFocus(FOCUS_V2) can build optimizedUrl
        val heroImageToken2 = "i_hisprod00002"
        val focusTag2 =
            """xp_fastly_1x1: {"preCrop":"150,150,x0,y0,safe","canvas":"100.0p,100.0p,offset-x0.0p,offset-y0.0p","bgColor":"000000","modelVersion":"FOCUS_V2"}"""
        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(
                    token = heroImageToken2,
                    type = Image.Type.HERO,
                    url = randomImageUrl(),
                ),
            ),
        )
        val suggestedHisImage2 = Image(
            token = testSetupHelper.createImage().token,
            url = randomImageUrl(),
            tags = listOf(focusTag2),
        )
        serviceEventFixture.createHeroImageSuggestions(
            productToken = product2.token,
            currentImageToken = heroImageToken2.toToken<IMAGE>(),
            suggestedImage = suggestedHisImage2,
            modelVersion = ModelVersion.HIS_V5_BAD,
            brandToken = brand.token,
        )
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = product2.token,
            suggestedImage = Image(token = testSetupHelper.createImage().token, url = randomImageUrl()),
            modelVersion = FOCUS_V2,
            brandToken = brand.token,
        )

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
        val layoutProduct1 = testSetupHelper.getLayoutProduct(product1)
        val layoutProduct2 = testSetupHelper.getLayoutProduct(product2)

        // Act & Assert - retailer session required for getAllExperiments()
        retailer.inSession {
            val productContentSuggestions = layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(product1.token, product2.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            ).mapValues { it.value.toApplicableForTest() }

            val enrichedProducts = rpcEnrichmentProductProducer.produces(
                layoutProducts = listOf(layoutProduct1, layoutProduct2),
                products = listOf(createProduct(product1.token), createProduct(product2.token)),
                optionCountByVariationTypeAndSwatchPreviewImages = swatchData,
                productContentSuggestions = productContentSuggestions,
                productTileImageOrientationDetail = null,
                tileVideoUrls = ProductTileVideoUrls(mapOf()),
            )
            assertThat(enrichedProducts).hasSize(2)
            with(enrichedProducts.single { it.token == product1.token }) {
                // HIS_V5_FINE applied: bestImage swapped to suggestedHisImage1
                assertThat(bestImage?.token).isEqualTo(suggestedHisImage1.token)
                // FOCUS V4 applied on top: optimizedUrl contains Fastly crop params
                assertThat(bestImage?.optimizedUrl)
                    .contains("bg-color=FFFFFF")
                    .contains("canvas=100.0p,100.0p,offset-x0.0p,offset-y0.0p")
                    .contains("precrop=120,120,x0,y0,safe")
            }
            with(enrichedProducts.single { it.token == product2.token }) {
                // HIS_V5_BAD applied: bestImage swapped to suggestedHisImage2
                assertThat(bestImage?.token).isEqualTo(suggestedHisImage2.token)
                // FOCUS FOCUS_V2 applied on top: optimizedUrl contains Fastly crop params
                assertThat(bestImage?.optimizedUrl)
                    .contains("bg-color=000000")
                    .contains("canvas=100.0p,100.0p,offset-x0.0p,offset-y0.0p")
                    .contains("precrop=150,150,x0,y0,safe")
            }
        }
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

    private fun getEnrichedProduct(
        productEvent: ProductEvent,
        products: List<ProductForEnrichment>,
        optionCountByVariationTypeAndSwatchImages: Map<Token<PRODUCT>, EnrichmentProductVariationData>,
        productContentSuggestions: Map<Token<PRODUCT>, ApplicableProductContentSuggestion> = mapOf(),
    ): EnrichmentProduct {
        val product = testSetupHelper.getLayoutProduct(productEvent)

        val enrichedProducts = rpcEnrichmentProductProducer.produces(
            layoutProducts = listOf(product),
            products = products,
            optionCountByVariationTypeAndSwatchPreviewImages = optionCountByVariationTypeAndSwatchImages,
            productContentSuggestions = productContentSuggestions,
            productTileImageOrientationDetail = null,
            tileVideoUrls = ProductTileVideoUrls(mapOf()),
        )
        assertThat(enrichedProducts).hasSize(1)
        return enrichedProducts.first()
    }
}
