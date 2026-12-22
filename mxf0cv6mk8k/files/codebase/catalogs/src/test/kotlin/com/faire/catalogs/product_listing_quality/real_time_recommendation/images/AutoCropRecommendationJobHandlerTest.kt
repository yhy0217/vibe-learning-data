package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.api.ApiException
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.ImageRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ServiceName
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.FakeOwningBrandCache
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class AutoCropRecommendationJobHandlerTest {
    private val imageRecommendationService = mockk<ImageRecommendationService>()
    private val owningBrandCache = FakeOwningBrandCache(
        productOwnership = mapOf(PRODUCT_TOKEN to Token.generate<BRAND>()),
    )
    private val sourceOfTruthChecker = mockk<ListingQualityRecommendationSourceOfTruthChecker>()
    private val serviceName = mockk<ServiceName>(relaxed = true)
    private val handler = AutoCropRecommendationJobHandler(
        imageRecommendationService,
        owningBrandCache,
        sourceOfTruthChecker,
        serviceName,
    )

    init {
        every { sourceOfTruthChecker.isSourceOfTruth(any(), any(), any()) } returns true
    }

    @Test
    fun `rate-limit failures back off for a long, jittered window`() {
        every { imageRecommendationService.generateAutoCropRecommendation(PRODUCT_TOKEN) } throws
            ApiException.tooManyRequests("Google Vision rate limited")

        val jobRun = handler.handle(AutoCropRecommendationJob(PRODUCT_TOKEN))

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        // Base 10 minutes (600s) plus up to 5 minutes (300s) of jitter.
        assertThat(jobRun.minRetryDelaySeconds).isBetween(600, 900)
    }

    @Test
    fun `non-rate-limit failures use the short default backoff`() {
        every { imageRecommendationService.generateAutoCropRecommendation(PRODUCT_TOKEN) } throws
            RuntimeException("boom")

        val jobRun = handler.handle(AutoCropRecommendationJob(PRODUCT_TOKEN))

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.minRetryDelaySeconds).isEqualTo(120)
    }

    @Test
    fun `generated recommendations complete the job`() {
        every { imageRecommendationService.generateAutoCropRecommendation(PRODUCT_TOKEN) } returns
            AutoCropRecommendationGenerationOutcome.UNABLE_TO_GENERATE_CROPS

        val jobRun = handler.handle(AutoCropRecommendationJob(PRODUCT_TOKEN))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }
}
