package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.jobs.ProcessFocusCropsSuggestionJob
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.MigratingProductListingQualityRecommendationCreator
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.FakeOwningBrandCache
import com.faire.product_listing_quality.auto_crop.data.AutoCropTag
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationHeroImageReview
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = "p_6t85a2urf7".toToken<PRODUCT>()
private val BRAND_TOKEN = "b_test123".toToken<BRAND>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProcessFocusCropsSuggestionHandlerTest {
    lateinit var handler: ProcessFocusCropsSuggestionHandler
    lateinit var mockHeroImageSuggestionsManager: HeroImageSuggestionsManager
    lateinit var mockMigratingRecommendationCreator: MigratingProductListingQualityRecommendationCreator
    lateinit var mockListingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker
    lateinit var mockServiceName: ServiceName
    private val owningBrandCache = FakeOwningBrandCache(
        productOwnership = mapOf(PRODUCT_TOKEN to BRAND_TOKEN),
    )

    @BeforeEach
    fun setup() {
        mockHeroImageSuggestionsManager = mockk<HeroImageSuggestionsManager>()
        mockMigratingRecommendationCreator = mockk<MigratingProductListingQualityRecommendationCreator>()
        mockListingQualityRecommendationSourceOfTruthChecker = mockk<ListingQualityRecommendationSourceOfTruthChecker>()
        mockServiceName = mockk<ServiceName>()

        every { mockListingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(any(), any(), any()) } returns true

        handler = ProcessFocusCropsSuggestionHandler(
            mockHeroImageSuggestionsManager,
            mockMigratingRecommendationCreator,
            mockListingQualityRecommendationSourceOfTruthChecker,
            owningBrandCache,
            mockServiceName,
        )
    }

    @Test
    fun `should apply crops and create recommendation when auto apply is enabled`() {
        // Arrange
        val job = createJob(shouldAutoApplySuggestion = true)
        val crudResult = HeroImageSuggestionsManager.CreationResult.SUCCESS(replacedImage = null)
        every {
            mockHeroImageSuggestionsManager.createCropSuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns crudResult
        every {
            mockMigratingRecommendationCreator.createForHeroImage(any(), any(), any(), any(), any(), any(), any())
        } returns ProductListingQualityRecommendation()

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `should skip if suggestion manager skipped`() {
        // Arrange
        val job = createJob()
        val crudResult = HeroImageSuggestionsManager.CreationResult.SKIP("Test skip message")
        every {
            mockHeroImageSuggestionsManager.createCropSuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns crudResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).isEqualTo(crudResult.message)
    }

    @Test
    fun `should return done if suggestion manager success`() {
        // Arrange
        val job = createJob()
        val crudResult = HeroImageSuggestionsManager.CreationResult.SUCCESS(replacedImage = null)
        every {
            mockHeroImageSuggestionsManager.createCropSuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns crudResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `buildCropSuggestions returns expected crop suggestions when both aspect ratios supplied`() {
        // Arrange
        val job = createJob()

        // Act
        val cropSuggestions = handler.buildCropSuggestions(job)

        // Assert
        assertThat(cropSuggestions.keys).containsExactlyInAnyOrder(
            ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_1_1,
            ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_3_4,
        )
        assertThat(cropSuggestions[ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_1_1])
            .isEqualTo(AutoCropTag(10, 20, 100, 200))
        assertThat(cropSuggestions[ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_3_4])
            .isEqualTo(AutoCropTag(30, 40, 300, 400))
    }

    @Test
    fun `buildCropSuggestions returns single suggestion when only one aspect ratio supplied`() {
        // Arrange
        val job = createJob(
            ar3x4Width = null,
            ar3x4Height = null,
        )

        // Act
        val cropSuggestions = handler.buildCropSuggestions(job)

        // Assert
        assertThat(cropSuggestions.keys).containsExactlyInAnyOrder(
            ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_1_1,
        )
        assertThat(cropSuggestions[ProductListingQualityRecommendationHeroImageReview.AutoCropType.AUTO_CROP_1_1])
            .isEqualTo(AutoCropTag(10, 20, 100, 200))
    }

    @Test
    fun `buildCropsSuggestions returns empty suggestions when no crop data is supplied`() {
        // Arrange
        val job = createJob(
            ar1x1x = null,
            ar1x1y = null,
            ar1x1Width = null,
            ar1x1Height = null,
            ar3x4x = null,
            ar3x4y = null,
            ar3x4Width = null,
            ar3x4Height = null,
        )

        // Act
        val cropSuggestions = handler.buildCropSuggestions(job)

        // Assert
        assertThat(cropSuggestions.keys).isEmpty()
    }

    private fun createJob(
        productToken: String = PRODUCT_TOKEN.id,
        imageToken: String = "i_6t85a2urf7",
        ar1x1x: Int? = 10,
        ar1x1y: Int? = 20,
        ar1x1Width: Int? = 100,
        ar1x1Height: Int? = 200,
        ar3x4x: Int? = 30,
        ar3x4y: Int? = 40,
        ar3x4Width: Int? = 300,
        ar3x4Height: Int? = 400,
        modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V4,
        shouldAutoApplySuggestion: Boolean = false,
    ): ProcessFocusCropsSuggestionJob {
        return ProcessFocusCropsSuggestionJob(
            productToken = productToken,
            imageToken = imageToken,
            ar1x1x = ar1x1x,
            ar1x1y = ar1x1y,
            ar1x1Width = ar1x1Width,
            ar1x1Height = ar1x1Height,
            ar3x4x = ar3x4x,
            ar3x4y = ar3x4y,
            ar3x4Width = ar3x4Width,
            ar3x4Height = ar3x4Height,
            modelVersion = modelVersion,
            shouldAutoApplySuggestion = shouldAutoApplySuggestion,
        )
    }
}
