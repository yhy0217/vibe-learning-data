package com.faire.catalogs.products.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.backfill.SeasonalMistagCorrectionRowsMetric.Outcome
import com.faire.catalogs.products.service.ReturnabilityUpdater
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.NonReturnableReason.HOLIDAY
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RETURNS)

private const val HEADER = "PRODUCT_TOKEN"

/**
 * Reads `PRODUCT_TOKEN` rows from the frozen Analytics list and ignores the seasonal final-sale reason on each listed
 * product that is still seasonal and has no existing override.
 */
@Singleton
@TagProductArea(ProductArea.RETURNS)
@NotifyAfter("2027-03-08")
internal class SeasonalMistagCorrectionS3Backfill @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val returnabilityUpdater: ReturnabilityUpdater,
) : S3FileLinesBackfill() {
    override val staticPrefix = FILE_NAME

    override fun runBatch(records: List<String>, config: BackfillConfig<NoParameters>) {
        val productTokens = records.mapNotNull { record ->
            val line = record.trim()
            when {
                line.isEmpty() || line == HEADER -> null
                ',' in line || !line.isValidTokenOf(PRODUCT) -> {
                    logger.warn("Skipping malformed seasonal mistag correction row")
                    SeasonalMistagCorrectionRowsMetric.record(Outcome.INVALID, config.dryRun)
                    null
                }
                else -> line.toToken<PRODUCT>()
            }
        }
        if (productTokens.isEmpty()) return

        correct(productTokens, config.dryRun).forEach { SeasonalMistagCorrectionRowsMetric.record(it, config.dryRun) }
    }

    private fun correct(productTokens: List<Token<PRODUCT>>, dryRun: Boolean): List<Outcome> {
        return transactor.callPrimary { session ->
            val dbProductsByToken = productFetcher.findMutableByTokens(session, productTokens.toSet())
                .associateBy { it.token }
            productTokens.map { productToken ->
                val dbProduct = dbProductsByToken[productToken]
                when {
                    dbProduct == null -> Outcome.MISSING
                    dbProduct.ignoredNonReturnableReason != null -> Outcome.ALREADY_OVERRIDDEN
                    dbProduct.nonReturnableReason != HOLIDAY -> Outcome.NO_LONGER_SEASONAL
                    dryRun -> Outcome.WOULD_APPLY
                    else -> {
                        returnabilityUpdater.updateNonReturnabilityInSession(session, dbProduct, ignoredReason = HOLIDAY)
                        Outcome.APPLIED
                    }
                }
            }
        }
    }

    companion object {
        const val FILE_NAME = "seasonal_mistag_correction.csv"
    }
}
