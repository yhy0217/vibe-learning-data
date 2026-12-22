package com.faire.product_listing_quality.suggestion

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CartsListingQualitySuggestionFetcherIntegrationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var fetcher: CartsListingQualitySuggestionFetcher

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product1: ProductEvent
    private lateinit var product2: ProductEvent
    private val hisModelVersion = HeroImageRecommendation.ModelVersion.V3
    private val focusModelVersion = HeroImageRecommendation.ModelVersion.FOCUS_V2

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        product2 = testSetupHelper.publishProduct(brandToken = brand.token)

        // Enable experiments so getSuggestions() doesn't early return
        productExperimentation.setupExperimentation(
            enableHisModelVersions = listOf(hisModelVersion),
            enableFocusModelVersions = listOf(focusModelVersion),
        )
    }

    @Test
    fun `fetcher should fetch and construct suggestion correctly`() {
        val swapImageToken = Token.generate<IMAGE>()
        val cropImageToken = Token.generate<IMAGE>()
        testSetupHelper.createProductOption(productToken = product1.token)
        testSetupHelper.createProductOption(productToken = product1.token)

        createSuggestion(
            productToken = product1.token,
            type = ListingQualityHeroImageSuggestionType.CROP,
            state = ListingQualityHeroImageSuggestionState.ACTIVE,
            suggestedImageToken = cropImageToken,
            modelVersion = focusModelVersion,
        )
        createSuggestion(
            productToken = product1.token,
            type = ListingQualityHeroImageSuggestionType.SWAP,
            state = ListingQualityHeroImageSuggestionState.ACTIVE,
            suggestedImageToken = swapImageToken,
            modelVersion = hisModelVersion,
        )

        val result = retailerUserTester.inSession {
            fetcher.getSuggestions(
                productTokens = listOf(product1.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        assertThat(result).hasSize(1)
        val contentSuggestion = result[product1.token]
        assertThat(contentSuggestion?.productToken).isEqualTo(product1.token)
        assertThat(contentSuggestion?.heroImage?.image?.token).isEqualTo(swapImageToken.id)
        assertThat(contentSuggestion?.heroImage?.focusImage?.token).isEqualTo(cropImageToken.id)
        assertThat(contentSuggestion?.heroImage?.hisModelVersion).isEqualTo(hisModelVersion)
        assertThat(contentSuggestion?.heroImage?.focusModelVersion).isEqualTo(focusModelVersion)
        assertThat(contentSuggestion?.supplement?.optionCount).isEqualTo(2)
    }

    @Test
    fun `only returns ACTIVE suggestions and filters out non-ACTIVE states`() {
        val activeImageToken = Token.generate<IMAGE>()
        val staleImageToken = Token.generate<IMAGE>()
        val appliedImageToken = Token.generate<IMAGE>()
        val revertedImageToken = Token.generate<IMAGE>()

        val product3 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product4 = testSetupHelper.publishProduct(brandToken = brand.token)

        // Create suggestions with different states
        createSuggestion(
            productToken = product1.token,
            type = ListingQualityHeroImageSuggestionType.SWAP,
            state = ListingQualityHeroImageSuggestionState.ACTIVE,
            suggestedImageToken = activeImageToken,
            modelVersion = hisModelVersion,
        )
        createSuggestion(
            productToken = product2.token,
            type = ListingQualityHeroImageSuggestionType.SWAP,
            state = ListingQualityHeroImageSuggestionState.STALE,
            suggestedImageToken = staleImageToken,
            modelVersion = hisModelVersion,
        )
        createSuggestion(
            productToken = product3.token,
            type = ListingQualityHeroImageSuggestionType.SWAP,
            state = ListingQualityHeroImageSuggestionState.APPLIED,
            suggestedImageToken = appliedImageToken,
            modelVersion = hisModelVersion,
        )
        createSuggestion(
            productToken = product4.token,
            type = ListingQualityHeroImageSuggestionType.SWAP,
            state = ListingQualityHeroImageSuggestionState.REVERTED,
            suggestedImageToken = revertedImageToken,
            modelVersion = hisModelVersion,
        )

        val result = retailerUserTester.inSession {
            fetcher.getSuggestions(
                productTokens = listOf(product1.token, product2.token, product3.token, product4.token),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
        }

        // Only product1 with ACTIVE state should be returned
        assertThat(result).hasSize(4)
        assertThat(result[product1.token]?.heroImage?.image?.token).isEqualTo(activeImageToken.id)
        assertThat(result[product2.token]?.hasNoSuggestion()).isTrue()
        assertThat(result[product3.token]?.hasNoSuggestion()).isTrue()
        assertThat(result[product4.token]?.hasNoSuggestion()).isTrue()
    }

    private fun createSuggestion(
        productToken: Token<PRODUCT>,
        type: ListingQualityHeroImageSuggestionType,
        state: ListingQualityHeroImageSuggestionState,
        suggestedImageToken: Token<IMAGE> = Token.generate<IMAGE>(),
        modelVersion: HeroImageRecommendation.ModelVersion,
    ): ListingQualityHeroImageSuggestionEvent {
        return testSetupHelper.createHeroImageSuggestion(
            productToken = productToken,
            currentImageToken = Token.generate<IMAGE>(),
            suggestedImage = Image(token = suggestedImageToken.id, url = "https://example.com/image.jpg"),
            modelVersion = modelVersion,
            eventState = state,
            eventType = type,
            brandToken = brand.token,
        )
    }
}
