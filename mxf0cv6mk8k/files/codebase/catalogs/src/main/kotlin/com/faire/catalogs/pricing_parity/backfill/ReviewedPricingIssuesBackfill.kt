package com.faire.catalogs.pricing_parity.backfill
import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.PrepareBackfillConfig
import com.faire.backfila.client.S3FileLinesBackfill
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Applies human reviewer decisions from an S3 CSV: transitions REVIEW_REQUIRED rows to PENDING
 * (valid) or INVALID (invalid). Unmatched rows are skipped and logged.
 *
 * ## Expected S3 object key (temp engineering bucket)
 *
 * ```
 *   reviewed_pricing_issues_backfill.csv
 * ```
 *
 * ## CSV format (no header row)
 *
 * Each row: `product_option_token,canonical_crawl_token,status` where `status` is `valid` or
 * `invalid`. All three fields must be non-empty. Rows are matched by `product_option_token` and
 * `canonical_crawl_token`.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-03-01")
internal class ReviewedPricingIssuesBackfill @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    private val transactor: Transactor,
) : S3FileLinesBackfill() {

    override val staticPrefix = REVIEWED_PRICING_ISSUES_BACKFILL_CSV

    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<NoParameters>) {
        if (records.isEmpty()) return

        for (chunk in records.chunked(LINE_CHUNK_SIZE)) {
            val validatedRows = chunk.mapNotNull { tryParseValidatedCsvRow(it) }
            if (validatedRows.isEmpty()) continue

            if (config.dryRun) {
                val reviewRequiredExistsByRow = transactor.callPrimaryReadOnly { session ->
                    validatedRows.map { issue -> findReviewRequiredRow(session, issue) != null }
                }
                for ((issue, reviewRequiredExists) in validatedRows.zip(reviewRequiredExistsByRow)) {
                    logger.info(
                        "[DRY RUN] Would apply reviewer decision",
                        mapOf(
                            "productOptionToken" to issue.productOptionToken.id,
                            "canonicalCrawlToken" to issue.canonicalCrawlToken,
                            "decision" to issue.decision.name,
                            "reviewRequiredRowExists" to reviewRequiredExists,
                        ),
                    )
                }
            } else {
                val skippedIssues = mutableListOf<ReviewedPricingIssue>()
                transactor.callPrimary { session ->
                    for (issue in validatedRows) {
                        val dbProductUniverseProductOptionPrice = findReviewRequiredRow(session, issue)
                        if (dbProductUniverseProductOptionPrice == null) {
                            skippedIssues.add(issue)
                            continue
                        }
                        dbProductUniverseProductOptionPrice.transitionStatus(
                            session = session,
                            newStatus = issue.targetStatus(),
                            clock = clock,
                        )
                    }
                }
                for (issue in skippedIssues) {
                    logIngestionSkip(
                        reason = "not_review_required",
                        productOptionToken = issue.productOptionToken.id,
                        canonicalCrawlToken = issue.canonicalCrawlToken,
                        rawLine = issue.toCsvLine(),
                    )
                }
            }
        }
    }

    /**
     * Returns a parsed row, or null if the line is blank, a header row, or fails validation
     * (invalid rows are logged once here).
     */
    private fun tryParseValidatedCsvRow(rawLine: String): ReviewedPricingIssue? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val rowValues = splitCsvLine(line)
        if (isHeaderLine(rowValues)) return null

        val productOptionTokenStr = rowValues.getOrNull(S3FileIndexes.PRODUCT_OPTION_TOKEN)?.trim().orEmpty()
        val canonicalCrawlStr = rowValues.getOrNull(S3FileIndexes.CANONICAL_CRAWL_TOKEN)?.trim().orEmpty()
        val statusStr = rowValues.getOrNull(S3FileIndexes.STATUS)?.trim().orEmpty()

        val productOptionToken = productOptionTokenStr.toTokenOrNull<PRODUCT_OPTION>()
        val decision = ReviewedPricingIssuesDecision.from(statusStr.lowercase())
        if (productOptionTokenStr.isEmpty() ||
            canonicalCrawlStr.isEmpty() ||
            statusStr.isEmpty() ||
            productOptionToken == null ||
            decision == null
        ) {
            logInvalidInput(
                productOptionToken = productOptionTokenStr,
                canonicalCrawlToken = canonicalCrawlStr,
                status = statusStr,
                rawLine = line,
            )
            return null
        }

        return ReviewedPricingIssue(
            productOptionToken = productOptionToken,
            canonicalCrawlToken = canonicalCrawlStr,
            decision = decision,
        )
    }

    private fun isHeaderLine(rowValues: List<String>): Boolean {
        return rowValues.getOrNull(S3FileIndexes.PRODUCT_OPTION_TOKEN)
            ?.trim()
            ?.equals("product_option_token", ignoreCase = true) == true
    }

    private fun logInvalidInput(
        productOptionToken: String,
        canonicalCrawlToken: String,
        status: String,
        rawLine: String,
    ) {
        logger.warn(
            "ReviewedPricingIssuesBackfill invalid input",
            mapOf(
                "product_option_token" to productOptionToken,
                "canonical_crawl_token" to canonicalCrawlToken,
                "status" to status,
                "raw_csv_line" to rawLine,
            ),
        )
    }

    private fun logIngestionSkip(
        reason: String,
        productOptionToken: String,
        canonicalCrawlToken: String,
        rawLine: String,
    ) {
        logger.warn(
            "ReviewedPricingIssuesBackfill ingestion skip",
            mapOf(
                "reason" to reason,
                "product_option_token" to productOptionToken,
                "canonical_crawl_token" to canonicalCrawlToken,
                "raw_csv_line" to rawLine,
            ),
        )
    }

    companion object {
        const val REVIEWED_PRICING_ISSUES_BACKFILL_CSV = "reviewed_pricing_issues_backfill.csv"

        private const val LINE_CHUNK_SIZE = 100

        private object S3FileIndexes {
            const val PRODUCT_OPTION_TOKEN = 0
            const val CANONICAL_CRAWL_TOKEN = 1
            const val STATUS = 2
        }
    }
}

private fun findReviewRequiredRow(
    session: ReadSession,
    issue: ReviewedPricingIssue,
): DbCatalogProductUniverseProductOptionPrice? {
    return ProductUniverseProductOptionPriceQueries.findByProductOptionTokenCanonicalCrawlAndStatus(
        session = session,
        productOptionToken = issue.productOptionToken,
        canonicalCrawlToken = issue.canonicalCrawlToken,
        status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
    )
}

private fun ReviewedPricingIssue.toCsvLine(): String {
    val statusStr = when (decision) {
        ReviewedPricingIssuesDecision.VALID -> "valid"
        ReviewedPricingIssuesDecision.INVALID -> "invalid"
    }
    return "${productOptionToken.id},$canonicalCrawlToken,$statusStr"
}

private fun splitCsvLine(line: String): List<String> = line.split(",")
