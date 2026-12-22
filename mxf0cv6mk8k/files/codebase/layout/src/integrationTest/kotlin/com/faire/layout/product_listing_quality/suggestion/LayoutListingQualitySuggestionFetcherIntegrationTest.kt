package com.faire.layout.product_listing_quality.suggestion

import com.faire.catalogs.product_listing_quality.createHeroImageCropSuggestions
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForDescriptionFormatting
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.DescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class LayoutListingQualitySuggestionFetcherIntegrationTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutListingQualitySuggestionFetcher: LayoutListingQualitySuggestionFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions fetches and constructs suggestions correctly`() {
        // Create fresh products and brand for this test
        val brand = testSetupHelper.createBrand()
        val testProduct = testSetupHelper.createProductForBrand(brand.token)
        val swapImageToken = Token.generate<IMAGE>()
        val cropImageToken = Token.generate<IMAGE>()

        // Create additional product options
        testSetupHelper.createProductOption(testProduct.token, brandToken = brand.token)
        testSetupHelper.createProductOption(testProduct.token, brandToken = brand.token)

        // Create CROP (Focus) suggestion
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = testProduct.token,
            suggestedImage = Image(
                token = cropImageToken.id,
                url = "https://example.com/crop.jpg",
            ),
            modelVersion = ModelVersion.FOCUS_V2,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        // Create SWAP (HIS) suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = testProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(
                token = swapImageToken.id,
                url = "https://example.com/swap.jpg",
            ),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(testProduct.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        assertThat(result).hasSize(1)
        val contentSuggestion = result[testProduct.token]
        assertThat(contentSuggestion?.productToken).isEqualTo(testProduct.token)
        // SWAP (HIS) image takes precedence over CROP (Focus)
        assertThat(contentSuggestion?.heroImage?.image?.token).isEqualTo(swapImageToken.id)
        assertThat(contentSuggestion?.heroImage?.focusImage?.token).isEqualTo(cropImageToken.id)
        assertThat(contentSuggestion?.heroImage?.hisModelVersion).isEqualTo(ModelVersion.V3)
        assertThat(contentSuggestion?.heroImage?.focusModelVersion).isEqualTo(ModelVersion.FOCUS_V2)
        // Product has 1 default option + 2 created = 3 total
        assertThat(contentSuggestion?.supplement?.optionCount).isEqualTo(3)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions returns only ACTIVE suggestions and filters out non-ACTIVE states`() {
        // Create fresh products and brand for this test
        val brand = testSetupHelper.createBrand()
        val activeProduct = testSetupHelper.createProductForBrand(brand.token)
        val staleProduct = testSetupHelper.createProductForBrand(brand.token)
        val appliedProduct = testSetupHelper.createProductForBrand(brand.token)
        val revertedProduct = testSetupHelper.createProductForBrand(brand.token)

        val activeImageToken = Token.generate<IMAGE>()
        val staleImageToken = Token.generate<IMAGE>()
        val appliedImageToken = Token.generate<IMAGE>()
        val revertedImageToken = Token.generate<IMAGE>()

        // Create ACTIVE suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = activeProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = activeImageToken.id, url = "https://example.com/active.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        // Create STALE suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = staleProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = staleImageToken.id, url = "https://example.com/stale.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.STALE,
            brandToken = brand.token,
        )

        // Create APPLIED suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = appliedProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = appliedImageToken.id, url = "https://example.com/applied.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.APPLIED,
            brandToken = brand.token,
        )

        // Create REVERTED suggestion
        serviceEventFixture.createHeroImageSuggestions(
            productToken = revertedProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = revertedImageToken.id, url = "https://example.com/reverted.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.REVERTED,
            brandToken = brand.token,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(
                    activeProduct.token,
                    staleProduct.token,
                    appliedProduct.token,
                    revertedProduct.token,
                ),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        // All products should be in the result, but only the ACTIVE one has a hero image
        assertThat(result).hasSize(4)
        assertThat(result[activeProduct.token]?.heroImage?.image?.token).isEqualTo(activeImageToken.id)
        assertThat(result[staleProduct.token]?.hasNoSuggestion()).isTrue()
        assertThat(result[appliedProduct.token]?.hasNoSuggestion()).isTrue()
        assertThat(result[revertedProduct.token]?.hasNoSuggestion()).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions returns suggestions for all model versions`() {
        // Create fresh products and brand for this test
        val brand = testSetupHelper.createBrand()
        val productV2 = testSetupHelper.createProductForBrand(brand.token)
        val productV3 = testSetupHelper.createProductForBrand(brand.token)
        val productFocus = testSetupHelper.createProductForBrand(brand.token)

        val imageTokenV2 = Token.generate<IMAGE>()
        val imageTokenV3 = Token.generate<IMAGE>()
        val imageTokenFocus = Token.generate<IMAGE>()

        // Create suggestion with V2
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productV2.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = imageTokenV2.id, url = "https://example.com/v2.jpg"),
            modelVersion = ModelVersion.V2,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        // Create suggestion with V3
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productV3.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = imageTokenV3.id, url = "https://example.com/v3.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        // Create suggestion with FOCUS_V2
        serviceEventFixture.createHeroImageCropSuggestions(
            productToken = productFocus.token,
            suggestedImage = Image(token = imageTokenFocus.id, url = "https://example.com/focus.jpg"),
            modelVersion = ModelVersion.FOCUS_V2,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(productV2.token, productV3.token, productFocus.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        // All products should have suggestions regardless of model version
        assertThat(result).hasSize(3)
        assertThat(result[productV2.token]?.heroImage?.image?.token).isEqualTo(imageTokenV2.id)
        assertThat(result[productV2.token]?.heroImage?.hisModelVersion).isEqualTo(ModelVersion.V2)
        assertThat(result[productV3.token]?.heroImage?.image?.token).isEqualTo(imageTokenV3.id)
        assertThat(result[productV3.token]?.heroImage?.hisModelVersion).isEqualTo(ModelVersion.V3)
        assertThat(result[productFocus.token]?.heroImage?.image).isNull()
        assertThat(result[productFocus.token]?.heroImage?.focusImage?.token).isEqualTo(imageTokenFocus.id)
        assertThat(result[productFocus.token]?.heroImage?.focusModelVersion).isEqualTo(ModelVersion.FOCUS_V2)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions handles products without suggestions`() {
        // Create fresh products and brand for this test
        val brand = testSetupHelper.createBrand()
        val productWithSuggestion = testSetupHelper.createProductForBrand(brand.token)
        val productWithoutSuggestion = testSetupHelper.createProductForBrand(brand.token)
        val imageToken = Token.generate<IMAGE>()

        // Only create suggestion for one product
        serviceEventFixture.createHeroImageSuggestions(
            productToken = productWithSuggestion.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = imageToken.id, url = "https://example.com/suggested.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(productWithSuggestion.token, productWithoutSuggestion.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        // Both products should be in result
        assertThat(result).hasSize(2)
        assertThat(result[productWithSuggestion.token]?.heroImage?.image?.token).isEqualTo(imageToken.id)
        assertThat(result[productWithoutSuggestion.token]?.hasNoSuggestion()).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions returns empty map when HeroImage not in suggestion types`() {
        val brand = testSetupHelper.createBrand()
        val testProduct = testSetupHelper.createProductForBrand(brand.token)

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(testProduct.token),
                suggestionTypes = setOf(), // Empty set
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions fetches description suggestions when Description type is specified`() {
        val brand = testSetupHelper.createBrand()
        val testProduct = testSetupHelper.createProductForBrand(brand.token)
        val descriptionText = "This is a suggested description"

        serviceEventFixture.createListingQualityRecommendationForDescriptionFormatting(
            productToken = testProduct.token,
            brandToken = brand.token,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedDescription = descriptionText,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(testProduct.token),
                suggestionTypes = setOf(ContentSuggestionType.Description),
            )
        }

        assertThat(result).hasSize(1)
        val suggestion = result[testProduct.token]
        assertThat(suggestion).isNotNull()
        with(suggestion!!) {
            assertThat(heroImage).isNull()
            assertThat(description?.text).isEqualTo(descriptionText)
            assertThat(description?.modelVersion)
                .isEqualTo(DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getSuggestions fetches both hero image and description suggestions when both types requested`() {
        val brand = testSetupHelper.createBrand()
        val testProduct = testSetupHelper.createProductForBrand(brand.token)
        val swapImageToken = Token.generate<IMAGE>()
        val descriptionText = "This is a suggested description"

        serviceEventFixture.createHeroImageSuggestions(
            productToken = testProduct.token,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = swapImageToken.id, url = "https://example.com/swap.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )
        serviceEventFixture.createListingQualityRecommendationForDescriptionFormatting(
            productToken = testProduct.token,
            brandToken = brand.token,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedDescription = descriptionText,
        )

        val result = retailer.inSession {
            layoutListingQualitySuggestionFetcher.getSuggestions(
                productTokens = listOf(testProduct.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage, ContentSuggestionType.Description),
            )
        }

        assertThat(result).hasSize(1)
        val suggestion = result[testProduct.token]
        assertThat(suggestion?.heroImage?.image?.token).isEqualTo(swapImageToken.id)
        assertThat(suggestion?.description?.text).isEqualTo(descriptionText)
    }
}
