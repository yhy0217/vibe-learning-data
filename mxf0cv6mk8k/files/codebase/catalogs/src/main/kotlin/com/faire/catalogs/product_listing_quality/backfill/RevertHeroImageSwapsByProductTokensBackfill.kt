package com.faire.catalogs.product_listing_quality.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager.AppliedSwapRevertResult
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)
private val MODEL_VERSION = ModelVersion.HIS_V5_BAD

/**
 * Reverts APPLIED HIS_V5_BAD hero image swaps for product tokens listed in an S3 CSV.
 * Products whose hero has changed since the swap, or whose original hero image is gone, are skipped.
 *
 * Upload [FILE_NAME] to the temp engineering bucket with one `p_…` token per line and no header.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
@NotifyAfter("2026-11-13")
internal class RevertHeroImageSwapsByProductTokensBackfill @Inject constructor(
    private val heroImageSuggestionsManager: HeroImageSuggestionsManager,
) : S3FileLinesBackfill() {

    override val staticPrefix = FILE_NAME

    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val rawProductToken = record.trim()
        if (rawProductToken.isEmpty()) {
            return
        }

        if (!rawProductToken.isValidTokenOf(PRODUCT)) {
            logger.warn(
                "Invalid product token in S3 backfill record",
                CustomLogDetails.metadata("record" to rawProductToken),
            )
            return
        }

        val productToken = rawProductToken.toToken<PRODUCT>()
        try {
            val result = heroImageSuggestionsManager.revertAppliedSwapForCurrentHero(
                productToken = productToken,
                modelVersion = MODEL_VERSION,
                dryRun = config.dryRun,
            )
            val metadata = CustomLogDetails.metadata(
                "productToken" to productToken,
                "modelVersion" to MODEL_VERSION,
                "result" to result,
            )
            when (result) {
                AppliedSwapRevertResult.PRODUCT_NOT_FOUND ->
                    logger.warn("Product token from S3 backfill was not found", metadata)
                AppliedSwapRevertResult.REVERTED,
                AppliedSwapRevertResult.WOULD_REVERT,
                AppliedSwapRevertResult.NO_HERO_IMAGE,
                AppliedSwapRevertResult.NO_APPLIED_SWAP_FOR_CURRENT_HERO,
                AppliedSwapRevertResult.MULTIPLE_APPLIED_SWAPS_FOR_CURRENT_HERO,
                AppliedSwapRevertResult.ORIGINAL_HERO_IMAGE_NOT_ON_PRODUCT,
                -> logger.info("Hero image swap revert result", metadata)
            }
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to revert hero image swap",
                CustomLogDetails.metadata(
                    "productToken" to productToken,
                    "modelVersion" to MODEL_VERSION,
                ),
            )
        }
    }

    companion object {
        const val FILE_NAME = "lq_incident_20261009_his_revert_list.csv"
    }
}
