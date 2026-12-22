package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.ERROR_FAILED_INITIAL_GENERATION
import com.faire.proto.product_listing_quality.AdminGenerateRealTimeDescriptionRecommendationResponse.Error.INELIGIBLE_FAILED_FORMAT_CHECK
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationJobHandlerTest {
    private val service = mockk<DescriptionRecommendationService>()
    private val handler = DescriptionRecommendationJobHandler(service)

    @Test
    fun `ineligible outcomes are skipped, not retried`() {
        assertThat(stateFor(DescriptionRecommendationGenerationOutcome.INELIGIBLE(INELIGIBLE_FAILED_FORMAT_CHECK)))
            .isEqualTo(RunState.SKIPPED)
    }

    @Test
    fun `error outcomes are retried`() {
        assertThat(stateFor(DescriptionRecommendationGenerationOutcome.ERROR(ERROR_FAILED_INITIAL_GENERATION)))
            .isEqualTo(RunState.RETRY)
    }

    private fun stateFor(outcome: DescriptionRecommendationGenerationOutcome): RunState {
        every { service.generatedRecommendation(PRODUCT_TOKEN) } returns outcome
        return handler.handle(DescriptionRecommendationJob(PRODUCT_TOKEN)).state
    }
}
