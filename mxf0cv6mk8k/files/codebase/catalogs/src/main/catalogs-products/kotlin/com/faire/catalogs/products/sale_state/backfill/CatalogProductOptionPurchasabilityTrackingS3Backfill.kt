package com.faire.catalogs.products.sale_state.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTrackingTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.format.DateTimeFormat

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

private const val DELIMITER = ","
private val DATETIME_FORMATTER = DateTimeFormat.forPattern("yyyy-MM-dd HH:mm:ss.SSS")

@MovedFrom("com.faire.catalogs.products.sale_state.CatalogProductOptionPurchasabilityTrackingS3Backfill")
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
internal class CatalogProductOptionPurchasabilityTrackingS3Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    private val factory: DbCatalogProductOptionPurchasabilityTracking.Factory,
) : S3FileLinesBackfill() {
    override val staticPrefix = "product_option_purchasability_tracking_backfill.csv"

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getAnalyticsBucket(env)
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<NoParameters>) {
        val parsedRecords = records.mapNotNull { record ->
            parseRecord(record)
        }

        logger.info("Processing ${parsedRecords.size} valid tracking records out of ${records.size} total records in this batch")

        if (parsedRecords.isEmpty()) {
            return
        }

        if (config.dryRun) {
            runDryBatch(parsedRecords)
        } else {
            runWetBatch(parsedRecords)
        }
    }

    private fun runDryBatch(parsedRecords: List<ParsedRecord>) {
        transactor.callPrimaryReadOnly { session ->
            val productOptionTokens = parsedRecords.map { it.productOptionToken }
            val existingRecords = session.createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { tracking ->
                addIn(tracking.productOptionToken, productOptionTokens)
            }.list().associateBy { it.productOptionToken }

            for (parsed in parsedRecords) {
                val existingRecord = existingRecords[parsed.productOptionToken]

                if (existingRecord == null) {
                    logger.info(
                        "Dry run record: productOptionToken=${parsed.productOptionToken}, " +
                            "unpurchasableAt=${parsed.lastBecameUnpurchasableAt}, " +
                            "purchasableAt=${parsed.lastBecamePurchasableAt} - WOULD CREATE NEW RECORD",
                    )
                    continue
                }
                val shouldUpdate = shouldUpdateExistingRecord(session, existingRecord, parsed)

                if (shouldUpdate) {
                    logger.info(
                        "Dry run record: productOptionToken=${parsed.productOptionToken}, " +
                            "unpurchasableAt=${parsed.lastBecameUnpurchasableAt}, " +
                            "purchasableAt=${parsed.lastBecamePurchasableAt} - WOULD UPDATE EXISTING RECORD " +
                            "(existing: unpurchasableAt=${existingRecord.lastBecameUnpurchasableAt}, " +
                            "purchasableAt=${existingRecord.lastBecamePurchasableAt})",
                    )
                } else {
                    logger.info(
                        "Dry run record: productOptionToken=${parsed.productOptionToken}, " +
                            "unpurchasableAt=${parsed.lastBecameUnpurchasableAt}, " +
                            "purchasableAt=${parsed.lastBecamePurchasableAt} - WOULD SKIP " +
                            "(existing: unpurchasableAt=${existingRecord.lastBecameUnpurchasableAt}, " +
                            "purchasableAt=${existingRecord.lastBecamePurchasableAt})",
                    )
                }
            }
        }
    }

    private fun runWetBatch(parsedRecords: List<ParsedRecord>) {
        transactor.callPrimary { session ->
            val productOptionTokens = parsedRecords.map { it.productOptionToken }

            val existingRecords = session.createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { tracking ->
                addIn(tracking.productOptionToken, productOptionTokens)
            }.list().associateBy { it.productOptionToken }

            for (parsed in parsedRecords) {
                val existingRecord = existingRecords[parsed.productOptionToken]

                if (existingRecord == null) {
                    factory.createFromBackfill(
                        session = session,
                        productOptionToken = parsed.productOptionToken,
                        lastBecameUnpurchasableAt = parsed.lastBecameUnpurchasableAt,
                        lastBecamePurchasableAt = parsed.lastBecamePurchasableAt,
                    )
                    continue
                }

                val shouldUpdate = shouldUpdateExistingRecord(session, existingRecord, parsed)
                if (shouldUpdate) {
                    existingRecord.markUnpurchasable(parsed.lastBecameUnpurchasableAt)
                    session.update(existingRecord)
                    logger.info("Updated existing tracking for token: ${parsed.productOptionToken}")
                } else {
                    logger.info(
                        "Skipping update for token: ${parsed.productOptionToken} " +
                            "as tracking already exists and no update needed",
                    )
                }
            }
        }
    }

    private fun parseRecord(record: String): ParsedRecord? {
        val columns = record.split(DELIMITER)
        if (columns.size != 3) {
            logger.warn(
                "Incorrect record format for product option purchasability tracking backfill. " +
                    "Expected 3 fields, got ${columns.size}: $record",
            )
            return null
        }

        val productOptionToken = columns[0].trim().toTokenOrNull<PRODUCT_OPTION>()
        if (productOptionToken == null) {
            logger.warn("Invalid product option token, skipping record: $record")
            return null
        }

        val lastBecameUnpurchasableAtStr = columns[1].trim()
        val lastBecameUnpurchasableAt = try {
            DateTime.parse(lastBecameUnpurchasableAtStr, DATETIME_FORMATTER)
        } catch (e: Exception) {
            logger.warn(e, "Failed to parse LAST_BECAME_UNPURCHASABLE_AT: $lastBecameUnpurchasableAtStr for $productOptionToken")
            return null
        }

        val lastBecamePurchasableAtStr = columns[2].trim()
        val lastBecamePurchasableAt = if (lastBecamePurchasableAtStr.isNotEmpty()) {
            try {
                DateTime.parse(lastBecamePurchasableAtStr, DATETIME_FORMATTER)
            } catch (e: Exception) {
                logger.warn(e, "Failed to parse LAST_BECAME_PURCHASABLE_AT: $lastBecamePurchasableAtStr for $productOptionToken")
                return null
            }
        } else {
            null
        }

        if (lastBecamePurchasableAt != null && lastBecamePurchasableAt < lastBecameUnpurchasableAt) {
            logger.warn(
                "LAST_BECAME_PURCHASABLE_AT ($lastBecamePurchasableAt) is before " +
                    "LAST_BECAME_UNPURCHASABLE_AT ($lastBecameUnpurchasableAt) for $productOptionToken",
            )
            return null
        }

        return ParsedRecord(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = lastBecameUnpurchasableAt,
            lastBecamePurchasableAt = lastBecamePurchasableAt,
        )
    }

    private fun shouldUpdateExistingRecord(
        session: ReadSession,
        existingRecord: DbCatalogProductOptionPurchasabilityTracking,
        parsedRecord: ParsedRecord,
    ): Boolean {
        return existingRecord.lastBecameUnpurchasableAt == null &&
            existingRecord.lastBecamePurchasableAt != null &&
            parsedRecord.lastBecameUnpurchasableAt < existingRecord.lastBecamePurchasableAt
    }

    private data class ParsedRecord(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val lastBecameUnpurchasableAt: DateTime,
        val lastBecamePurchasableAt: DateTime?,
    )
}
