package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.backfill.S3GenerateDescriptionRecommendationsBackfill
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class S3DescriptionRecommendationBackfillTest {
    private val descriptionRecommendationService = mockk<DescriptionRecommendationService>()
    private val backfill = S3GenerateDescriptionRecommendationsBackfill(descriptionRecommendationService)

    @Test
    fun `calls description recommendation service with product token`() {
        val productToken = Token.generate<PRODUCT>()
        val receivedProductTokens = mutableListOf<Token<PRODUCT>>()
        every {
            descriptionRecommendationService.generatedRecommendation(capture(receivedProductTokens))
        } returns DescriptionRecommendationGenerationOutcome.GENERATED("Generated description")

        backfill.generateRecommendation(productToken)

        assertThat(receivedProductTokens).containsExactly(productToken)
    }
}
