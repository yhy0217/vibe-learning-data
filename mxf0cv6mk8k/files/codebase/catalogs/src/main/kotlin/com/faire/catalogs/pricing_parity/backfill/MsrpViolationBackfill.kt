package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * CSV-driven backfill for [DbCatalogProductUniverseProductOptionPrice] rows.
 *
 * Two modes via [Parameters.operationType]:
 * - [MsrpViolationBackfillOperationType.APPEND_NEW]: creates a new row when none exists for the
 *   (`productOptionToken`, `canonicalCrawlToken`) pair. Every required field must be present in the
 *   CSV row; rows missing any required field are skipped.
 * - [MsrpViolationBackfillOperationType.MODIFY_EXISTING]: updates an existing row in place. Only the
 *   identifier columns are required; any other field left blank is preserved, so the CSV only needs
 *   to supply the fields being changed. A supplied status is written directly, bypassing the state
 *   machine.
 *
 * Upload the CSV to the temp engineering S3 bucket. See [MsrpViolationCsvReader.Column] for the
 * mandatory header and fixed column order.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-07-01")
internal class MsrpViolationBackfill @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val transactor: Transactor,
) : S3DatasourceBackfill<String, MsrpViolationBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String {
        return config.parameters.csvFileName
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val operationType = config.parameters.parsedOperationType()

        val dataRecords = mutableListOf<String>()
        for (record in records) {
            // Since CSV rows are processed in batches, it's not possible to know which line
            // number the current row belongs to in the CSV. The header check must be done
            // for every row.
            if (MsrpViolationCsvReader.isHeaderLine(record)) {
                MsrpViolationCsvReader.validateHeader(record)
            } else {
                dataRecords.add(record)
            }
        }

        val rows = dataRecords.mapNotNull { MsrpViolationCsvReader.parse(it) }
        if (rows.isEmpty()) return

        transactor.callPrimary { session ->
            for (row in rows) {
                when (operationType) {
                    MsrpViolationBackfillOperationType.APPEND_NEW ->
                        appendNewRow(session, row, config.dryRun)
                    MsrpViolationBackfillOperationType.MODIFY_EXISTING ->
                        modifyExistingRow(session, row, config.dryRun)
                }
            }
        }
    }

    private fun appendNewRow(
        session: WriteSession,
        row: MsrpViolationCsvRow,
        dryRun: Boolean,
    ) {
        val requiredFields = MsrpViolationAppendRowValidator.validate(row) ?: return
        val referenceMsrpCents = checkNotNull(requiredFields.referenceMsrp.amountCents)
        val currency = checkNotNull(requiredFields.referenceMsrp.currency)

        val exists = ProductUniverseProductOptionPriceQueries
            .existsByProductOptionTokenAndCanonicalCrawlToken(
                session = session,
                productOptionToken = row.productOptionToken,
                canonicalCrawlToken = row.canonicalCrawlToken,
            )
        if (exists) {
            logger.info(
                "MsrpViolationBackfill APPEND_NEW: row already exists, skipping",
                mapOf(
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                ),
            )
            return
        }
        if (dryRun) {
            logger.info(
                "MsrpViolationBackfill dry run: would create row",
                mapOf(
                    "operationType" to MsrpViolationBackfillOperationType.APPEND_NEW.name,
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                ),
            )
            return
        }
        val createdToken = msrpMispricingIssueService.create(
            issue = MsrpMispricingIssue(
                brandToken = requiredFields.brandToken,
                productOptionToken = row.productOptionToken,
                productToken = requiredFields.productToken,
                referenceMsrpCents = referenceMsrpCents,
                currency = currency,
                pageOptionToken = row.pageOptionToken,
                canonicalCrawlToken = row.canonicalCrawlToken,
                capturedAt = requiredFields.capturedAt,
                status = requiredFields.status,
                rankingScore = row.rankingScore,
                isEgregious = row.isEgregious,
                sourceUrl = row.sourceUrl,
                sellerRelationship = null,
                source = requiredFields.source,
                issueType = requiredFields.issueType,
                sourceProductOptionName = row.sourceProductOptionName,
            ),
            session = session,
        )
        if (createdToken == null) {
            logger.error(
                "MsrpViolationBackfill APPEND_NEW: row creation failed",
                mapOf(
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                ),
            )
            return
        }
        logger.info(
            "MsrpViolationBackfill APPEND_NEW: row appended",
            mapOf(
                "productOptionToken" to row.productOptionToken.id,
                "canonicalCrawlToken" to row.canonicalCrawlToken,
            ),
        )
    }

    private fun modifyExistingRow(
        session: WriteSession,
        row: MsrpViolationCsvRow,
        dryRun: Boolean,
    ) {
        val dbPrice = ProductUniverseProductOptionPriceQueries
            .findByProductOptionTokenAndCanonicalCrawlToken(
                session = session,
                productOptionToken = row.productOptionToken,
                canonicalCrawlToken = row.canonicalCrawlToken,
            )
        if (dbPrice == null) {
            logger.info(
                "MsrpViolationBackfill MODIFY_EXISTING: row not found, skipping",
                mapOf(
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                ),
            )
            return
        }
        if (dryRun) {
            logger.info(
                "MsrpViolationBackfill dry run: would update row",
                mapOf(
                    "operationType" to MsrpViolationBackfillOperationType.MODIFY_EXISTING.name,
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                    "fieldsToModify" to getNamesOfFieldsToBeModified(row).joinToString(","),
                ),
            )
            return
        }
        dbPrice.updateFieldsFromBackfill(
            session = session,
            clock = clock,
            productToken = row.productToken,
            brandToken = row.brandToken,
            referenceMsrp = row.referenceMsrp,
            source = row.source,
            issueType = row.issueType,
            pageOptionToken = row.pageOptionToken,
            capturedAt = row.capturedAt,
            rankingScore = row.rankingScore,
            isEgregious = row.isEgregious,
            status = row.status,
            sourceUrl = row.sourceUrl,
            sourceProductOptionName = row.sourceProductOptionName,
        )
        logger.info(
            "MsrpViolationBackfill MODIFY_EXISTING: row updated",
            mapOf(
                "productOptionToken" to row.productOptionToken.id,
                "canonicalCrawlToken" to row.canonicalCrawlToken,
                "fieldsModified" to getNamesOfFieldsToBeModified(row).joinToString(","),
            ),
        )
    }

    /**
     * Names of the fields a `MODIFY_EXISTING` run would write, mirroring the non-null check in
     * [DbCatalogProductUniverseProductOptionPrice.updateFieldsFromBackfill]: a blank (null) CSV
     * value leaves the existing column untouched, so only non-null fields are reported.
     *
     * [MsrpViolationCsvRow.productOptionToken] and [MsrpViolationCsvRow.canonicalCrawlToken] are
     * excluded because they are identifier fields used to locate an existing entry and are never
     * modified.
     */
    private fun getNamesOfFieldsToBeModified(row: MsrpViolationCsvRow): List<String> {
        return buildList {
            if (row.productToken != null) add("productToken")
            if (row.brandToken != null) add("brandToken")
            if (row.referenceMsrp != null) add("referenceMsrp")
            if (row.source != null) add("source")
            if (row.pageOptionToken != null) add("pageOptionToken")
            if (row.capturedAt != null) add("capturedAt")
            if (row.rankingScore != null) add("rankingScore")
            if (row.isEgregious != null) add("isEgregious")
            if (row.status != null) add("status")
            if (row.sourceUrl != null) add("sourceUrl")
            if (row.issueType != null) add("issueType")
            if (row.sourceProductOptionName != null) add("sourceProductOptionName")
        }
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
        @Description("Operation type: APPEND_NEW to create rows, MODIFY_EXISTING to update rows")
        val operationType: String,
    ) {
        fun parsedOperationType(): MsrpViolationBackfillOperationType {
            return MsrpViolationBackfillOperationType.valueOf(operationType)
        }
    }
}

enum class MsrpViolationBackfillOperationType {
    APPEND_NEW,
    MODIFY_EXISTING,
}
