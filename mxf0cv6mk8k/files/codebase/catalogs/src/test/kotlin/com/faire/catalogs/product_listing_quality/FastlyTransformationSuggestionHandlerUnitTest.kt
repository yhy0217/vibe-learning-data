package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.FakeOwningBrandCache
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.FastlyImageParams.Type.FASTLY_1X1
import com.faire.product_listing_quality.FastlyImageParams.Type.FASTLY_3X4
import com.faire.product_listing_quality.FastlyImageParams.Type.XP_FASTLY_1X1
import com.faire.product_listing_quality.FastlyImageParams.Type.XP_FASTLY_3X4
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = "p_6t85a2urf7".toToken<PRODUCT>()
private val BRAND_TOKEN = "b_test123".toToken<BRAND>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class FastlyTransformationSuggestionHandlerUnitTest {
    lateinit var handler: FastlyTransformationSuggestionHandler
    lateinit var mockHeroImageSuggestionsManager: HeroImageSuggestionsManager
    lateinit var mockListingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker
    lateinit var mockServiceName: ServiceName
    private val owningBrandCache = FakeOwningBrandCache(
        productOwnership = mapOf(PRODUCT_TOKEN to BRAND_TOKEN),
    )

    @BeforeEach
    fun setup() {
        mockHeroImageSuggestionsManager = mockk<HeroImageSuggestionsManager>()
        mockListingQualityRecommendationSourceOfTruthChecker = mockk<ListingQualityRecommendationSourceOfTruthChecker>()
        mockServiceName = mockk<ServiceName>()

        every { mockListingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(any(), any(), any()) } returns true

        handler = FastlyTransformationSuggestionHandler(
            mockHeroImageSuggestionsManager,
            mockListingQualityRecommendationSourceOfTruthChecker,
            owningBrandCache,
            mockServiceName,
        )
    }

    @Test
    fun `should create fastly suggestion with both params when both provided`() {
        // Arrange
        val job = createJob(
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF"),
            params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF"),
        )
        val creationResult = HeroImageSuggestionsManager.CreationResult.SUCCESS(replacedImage = null)
        every {
            mockHeroImageSuggestionsManager.createFastlySuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns creationResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(result.message).isEqualTo("Fastly transformation suggestion created successfully.")
    }

    @Test
    fun `should create fastly suggestion with only 1x1 param when only 1x1 provided`() {
        // Arrange
        val job = createJob(
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF"),
            params3x4 = null,
        )
        val creationResult = HeroImageSuggestionsManager.CreationResult.SUCCESS(replacedImage = null)
        every {
            mockHeroImageSuggestionsManager.createFastlySuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns creationResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(result.message).isEqualTo("Fastly transformation suggestion created successfully.")
    }

    @Test
    fun `should create fastly suggestion with only 3x4 param when only 3x4 provided`() {
        // Arrange
        val job = createJob(
            params1x1 = null,
            params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF"),
        )
        val creationResult = HeroImageSuggestionsManager.CreationResult.SUCCESS(replacedImage = null)
        every {
            mockHeroImageSuggestionsManager.createFastlySuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns creationResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(result.message).isEqualTo("Fastly transformation suggestion created successfully.")
    }

    @Test
    fun `should return done early when no params provided`() {
        // Arrange
        val job = createJob(
            params1x1 = null,
            params3x4 = null,
        )

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.ABORTED)
        assertThat(result.message).isEqualTo("No Fastly transformation parameters provided; skipping suggestion creation.")
    }

    @Test
    fun `should return done with skip message when manager skips`() {
        // Arrange
        val job = createJob(
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF"),
        )
        val skipMessage = "Hero image has changed"
        val creationResult = HeroImageSuggestionsManager.CreationResult.SKIP(skipMessage)
        every {
            mockHeroImageSuggestionsManager.createFastlySuggestion(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns creationResult

        // Act
        val result = handler.handle(job)

        // Assert
        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).contains(skipMessage)
        assertThat(result.message).isEqualTo("Skipping creation of Fastly transformation suggestion: $skipMessage")
    }

    @Test
    fun `buildParamsMap should return both params with FASTLY types when shouldAutoApplySuggestion is true`() {
        // Arrange
        val params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF")
        val params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF")
        val modelVersion = ModelVersion.V4
        val job = createJob(
            modelVersion = modelVersion,
            shouldAutoApplySuggestion = true,
            params1x1 = params1x1,
            params3x4 = params3x4,
        )

        // Act
        val result = job.buildParamsMap()

        // Assert
        assertThat(result).hasSize(2)
        assertThat(result[FASTLY_1X1]).isNotNull()
        assertThat(result[FASTLY_1X1]?.preCrop).isEqualTo("120,120,10p,10p")
        assertThat(result[FASTLY_1X1]?.canvas).isEqualTo("1:1")
        assertThat(result[FASTLY_1X1]?.bgColor).isEqualTo("FFFFFF")
        assertThat(result[FASTLY_1X1]?.modelVersion).isEqualTo("V4")
        assertThat(result[FASTLY_3X4]).isNotNull()
        assertThat(result[FASTLY_3X4]?.preCrop).isEqualTo("120,160,10p,20p")
        assertThat(result[FASTLY_3X4]?.canvas).isEqualTo("3:4")
        assertThat(result[FASTLY_3X4]?.bgColor).isEqualTo("FFFFFF")
        assertThat(result[FASTLY_3X4]?.modelVersion).isEqualTo("V4")
    }

    @Test
    fun `buildParamsMap should return both params with XP_FASTLY types when shouldAutoApplySuggestion is false`() {
        // Arrange
        val params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF")
        val params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF")
        val modelVersion = ModelVersion.V3
        val job = createJob(
            modelVersion = modelVersion,
            shouldAutoApplySuggestion = false,
            params1x1 = params1x1,
            params3x4 = params3x4,
        )

        // Act
        val result = job.buildParamsMap()

        // Assert
        assertThat(result).hasSize(2)
        assertThat(result[XP_FASTLY_1X1]).isNotNull()
        assertThat(result[XP_FASTLY_1X1]?.preCrop).isEqualTo("120,120,10p,10p")
        assertThat(result[XP_FASTLY_1X1]?.canvas).isEqualTo("1:1")
        assertThat(result[XP_FASTLY_1X1]?.bgColor).isEqualTo("FFFFFF")
        assertThat(result[XP_FASTLY_1X1]?.modelVersion).isEqualTo("V3")
        assertThat(result[XP_FASTLY_3X4]).isNotNull()
        assertThat(result[XP_FASTLY_3X4]?.preCrop).isEqualTo("120,160,10p,20p")
        assertThat(result[XP_FASTLY_3X4]?.canvas).isEqualTo("3:4")
        assertThat(result[XP_FASTLY_3X4]?.bgColor).isEqualTo("FFFFFF")
        assertThat(result[XP_FASTLY_3X4]?.modelVersion).isEqualTo("V3")
    }

    private fun createJob(
        productToken: String = PRODUCT_TOKEN.id,
        imageToken: String = "i_6t85a2urf7",
        modelVersion: ModelVersion = ModelVersion.V3,
        shouldAutoApplySuggestion: Boolean = false,
        params1x1: FastlyImageParams? = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF"),
        params3x4: FastlyImageParams? = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF"),
    ): FastlyTransformationSuggestionJob {
        return FastlyTransformationSuggestionJob(
            productToken = productToken,
            imageToken = imageToken,
            modelVersion = modelVersion,
            shouldAutoApplySuggestion = shouldAutoApplySuggestion,
            params1x1 = params1x1,
            params3x4 = params3x4,
        )
    }
}
