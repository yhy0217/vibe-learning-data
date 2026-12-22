package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Generates a description recommendation for each product token in a CSV uploaded to S3.
 *
 * The CSV has a single column (no header) where each row is a product token:
 *   col 0 = product token
 *
 * Upload the file named [FILE_NAME] to the temp engineering bucket with one `p_…` token per line.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@NotifyAfter("2026-09-24")
internal class S3GenerateDescriptionRecommendationsBackfill @Inject constructor(
    private val descriptionRecommendationService: DescriptionRecommendationService,
) : S3FileLinesBackfill() {

    override val staticPrefix = FILE_NAME

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val rawProductToken = record.trim()
        if (rawProductToken.isEmpty()) return

        if (!rawProductToken.isValidTokenOf(PRODUCT)) {
            logger.warn("Skipping row with invalid product token: $record")
            return
        }

        val productToken = rawProductToken.toToken<PRODUCT>()

        if (config.dryRun) {
            logger.info("Dry run: would generate a description recommendation for product ${productToken.id}")
            return
        }

        when (val outcome = generateRecommendation(productToken)) {
            is DescriptionRecommendationGenerationOutcome.APPLIED,
            is DescriptionRecommendationGenerationOutcome.GENERATED,
            -> logger.info("Generated description recommendation for product ${productToken.id}")
            is DescriptionRecommendationGenerationOutcome.INELIGIBLE ->
                logger.info("Skipped ineligible product ${productToken.id}: ${outcome.reason}")
            is DescriptionRecommendationGenerationOutcome.CONCURRENCY_CONFLICT ->
                error("Failed to acquire description recommendation lock for product ${productToken.id}")
            is DescriptionRecommendationGenerationOutcome.ERROR ->
                error("Failed to generate description recommendation for product ${productToken.id}: ${outcome.error}")
            is DescriptionRecommendationGenerationOutcome.NOT_FOUND ->
                error("Product ${productToken.id} was not found")
            is DescriptionRecommendationGenerationOutcome.MISSING_TAXONOMY_TYPE ->
                error("Product ${productToken.id} is missing a taxonomy type")
        }
    }

    internal fun generateRecommendation(
        productToken: Token<PRODUCT>,
    ): DescriptionRecommendationGenerationOutcome =
        descriptionRecommendationService.generatedRecommendation(productToken)

    companion object {
        const val FILE_NAME = "enqueue_description_recommendation_product_tokens.csv"
    }
}
