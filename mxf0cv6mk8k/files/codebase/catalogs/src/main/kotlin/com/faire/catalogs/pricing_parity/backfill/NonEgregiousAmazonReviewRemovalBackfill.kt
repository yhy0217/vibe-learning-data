package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.ReferencePriceMatchResult
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.common.NotifyAfter
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val TRANSITION_REASON = "non_egregious_amazon_review_removal_backfill"

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-01-06")
internal class NonEgregiousAmazonReviewRemovalBackfill @Inject constructor(
    private val env: Env,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
    private val transactor: Transactor,
) : S3DatasourceBackfill<String, NonEgregiousAmazonReviewRemovalBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String = S3Buckets.getTempEngineeringBucket(env)

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String = config.parameters.csvFileName

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val dataRecords = mutableListOf<String>()
        for (record in records) {
            if (NonEgregiousAmazonReviewRemovalCsvReader.isHeaderLine(record)) {
                NonEgregiousAmazonReviewRemovalCsvReader.validateHeader(record)
            } else if (record.isNotBlank()) {
                dataRecords.add(record)
            }
        }

        val rows = dataRecords.mapNotNull { NonEgregiousAmazonReviewRemovalCsvReader.parse(it) }
        val removedQueueEntries = RemovedQueueEntries()
        val results = rows.map { row ->
            transactor.callPrimary { session ->
                processRow(
                    session = session,
                    row = row,
                    dryRun = config.dryRun,
                    removedQueueEntries = removedQueueEntries,
                )
            }
        }

        val queueRemovals = results.mapNotNull { it.queueRemoval }
        logger.info(
            "NonEgregiousAmazonReviewRemovalBackfill: batch completed",
            CustomLogDetails.metadata(
                mapOf(
                    "dryRun" to config.dryRun,
                    "dataRows" to dataRecords.size,
                    "invalidRows" to dataRecords.size - rows.size,
                    "deletedItemOptions" to queueRemovals.size,
                    "deletedItems" to queueRemovals.count { it.deleteItem },
                    "deletedAudits" to queueRemovals.count { it.deleteAudit },
                    "clearedAuditEscalationFlags" to queueRemovals.count { it.clearAuditEscalationFlag },
                ) + results.groupingBy { it.outcome.name }.eachCount() +
                    results.mapNotNull { it.reviewOutcome }.groupingBy { it.name }.eachCount(),
            ),
        )
    }

    private fun processRow(
        session: WriteSession,
        row: NonEgregiousAmazonReviewRemovalCsvRow,
        dryRun: Boolean,
        removedQueueEntries: RemovedQueueEntries,
    ): RowResult {
        val candidatePrices = ProductUniverseProductOptionPriceQueries.findByProductOptionTokenAndStatuses(
            session = session,
            productOptionToken = row.productOptionToken,
            statuses = listOf(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED),
        ).filter { it.source == ProductUniverseProductOptionPriceSource.AMAZON && it.isEgregious != true }
        val dbPrice = candidatePrices.singleOrNull()
        if (dbPrice == null) {
            val outcome = if (candidatePrices.isEmpty()) {
                RowOutcome.SKIPPED_NO_MATCH
            } else {
                RowOutcome.SKIPPED_MULTIPLE_MATCHES
            }
            logger.warn(
                "NonEgregiousAmazonReviewRemovalBackfill: skipping row",
                CustomLogDetails.metadata(
                    "dryRun" to dryRun,
                    "outcome" to outcome,
                    "productOptionToken" to row.productOptionToken,
                    "matchCount" to candidatePrices.size,
                ),
            )
            return RowResult(outcome = outcome, reviewOutcome = null, queueRemoval = null)
        }

        val dbItemOption = MsrpReviewItemProductOptionQueries.findByProductUniversePriceToken(session, dbPrice.token)
        val reviewVerdict = dbItemOption?.reviewItem?.toReviewVerdict(dbPrice.referenceMsrp)
        val outcome = if (reviewVerdict?.confirmsBrandAndReferencePrice == true) {
            RowOutcome.MOVED_TO_PENDING
        } else {
            RowOutcome.MOVED_TO_INVALID
        }
        val reviewOutcome = reviewVerdict?.reviewOutcome
        val queueRemoval = dbItemOption?.let { planQueueRemoval(session, it, removedQueueEntries) }

        logger.info(
            "NonEgregiousAmazonReviewRemovalBackfill: moving row out of review",
            CustomLogDetails.metadata(
                mapOf(
                    "dryRun" to dryRun,
                    "outcome" to outcome,
                    "productOptionToken" to row.productOptionToken,
                    "priceToken" to dbPrice.token,
                    "reviewOutcome" to (reviewOutcome?.name ?: "NONE"),
                ) + reviewVerdict?.toLogDetails().orEmpty() + queueRemoval.toLogDetails(),
            ),
        )

        if (!dryRun) {
            if (outcome == RowOutcome.MOVED_TO_PENDING) {
                msrpMispricingIssueService.reopenToPending(dbPrice.token, TRANSITION_REASON, session)
            } else {
                msrpMispricingIssueService.markInvalid(dbPrice.token, TRANSITION_REASON, session)
            }
            if (reviewOutcome != null) {
                msrpMispricingIssueService.recordReviewOutcome(dbPrice.token, reviewOutcome, session)
            }
            if (queueRemoval != null) {
                applyQueueRemoval(session, queueRemoval)
            }
        }
        return RowResult(outcome = outcome, reviewOutcome = reviewOutcome, queueRemoval = queueRemoval)
    }

    private fun planQueueRemoval(
        session: WriteSession,
        dbItemOption: DbMsrpReviewItemProductOption,
        removedQueueEntries: RemovedQueueEntries,
    ): QueueRemoval? {
        val dbItem = dbItemOption.reviewItem
        val dbAudit = MsrpReviewAuditQueries.findByTokenForUpdate(session, dbItem.auditToken)
        if (dbAudit.state !in MsrpReviewAuditState.ACTIVE_STATES) return null

        val remainingPriceTokens = MsrpReviewItemProductOptionQueries
            .findProductUniversePriceTokensByReviewItem(session, dbItem.token)
            .minus(dbItemOption.productUniversePriceToken)
            .minus(removedQueueEntries.priceTokens)
        val deleteItem = remainingPriceTokens.isEmpty()
        val deleteAudit = deleteItem && MsrpReviewItemQueries.findItemTokensByAudit(session, dbAudit.token)
            .toSet()
            .minus(dbItem.token)
            .minus(removedQueueEntries.itemTokens)
            .isEmpty()
        val clearAuditEscalationFlag = deleteItem &&
            !deleteAudit &&
            dbAudit.hasEscalatedItems &&
            dbItem.isCurrentlyEscalated() &&
            MsrpReviewItemQueries.countEscalatedItems(session, dbAudit.token) == 1L

        removedQueueEntries.priceTokens.add(dbItemOption.productUniversePriceToken)
        if (deleteItem) {
            removedQueueEntries.itemTokens.add(dbItem.token)
        }
        return QueueRemoval(
            dbItemOption = dbItemOption,
            dbItem = dbItem,
            dbAudit = dbAudit,
            deleteItem = deleteItem,
            deleteAudit = deleteAudit,
            clearAuditEscalationFlag = clearAuditEscalationFlag,
        )
    }

    private fun applyQueueRemoval(session: WriteSession, queueRemoval: QueueRemoval) {
        session.delete(queueRemoval.dbItemOption)
        if (queueRemoval.deleteItem) {
            session.delete(queueRemoval.dbItem)
        }
        if (queueRemoval.deleteAudit) {
            session.delete(queueRemoval.dbAudit)
        } else if (queueRemoval.clearAuditEscalationFlag) {
            queueRemoval.dbAudit.setHasEscalatedItems(session, false)
        }
    }

    private fun DbMsrpReviewItem.toReviewVerdict(referenceMsrp: FaireMoney): ReviewVerdict {
        return ReviewVerdict(
            initialReviewCompleted = initialReviewCompletedAt != null,
            qaReviewCompleted = qaReviewCompletedAt != null,
            initialReviewBypassStatus = initialReviewBypassStatus,
            brandMatchConfirmed = brandMatchConfirmed == true,
            referencePriceMatch = MsrpReviewReferencePriceMatchChecker.compareReviewPriceWithReferencePrice(
                reviewNoMatchReason = noMatchReason,
                reviewNoPriceReason = noPriceReason,
                reviewPrice = observedPrice(),
                reviewCaseSize = observedCaseSize,
                referenceMsrp = referenceMsrp,
            ),
        )
    }

    private fun QueueRemoval?.toLogDetails(): Map<String, Any> {
        if (this == null) return mapOf("removedFromQueue" to false)
        return mapOf(
            "removedFromQueue" to true,
            "reviewItemToken" to dbItem.token.id,
            "auditToken" to dbAudit.token.id,
            "deleteItem" to deleteItem,
            "deleteAudit" to deleteAudit,
            "clearAuditEscalationFlag" to clearAuditEscalationFlag,
        )
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
    )

    private data class ReviewVerdict(
        val initialReviewCompleted: Boolean,
        val qaReviewCompleted: Boolean,
        val initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus?,
        val brandMatchConfirmed: Boolean,
        val referencePriceMatch: ReferencePriceMatchResult,
    ) {
        val confirmsBrandAndReferencePrice: Boolean
            get() = (initialReviewCompleted || qaReviewCompleted) &&
                brandMatchConfirmed &&
                referencePriceMatch == ReferencePriceMatchResult.Match

        val reviewOutcome: ProductUniverseProductOptionPriceReviewStatus?
            get() = when {
                qaReviewCompleted && confirmsBrandAndReferencePrice -> QA_REVIEW_MANUALLY_VERIFIED
                qaReviewCompleted -> QA_REVIEW_MANUALLY_REJECTED
                initialReviewCompleted && confirmsBrandAndReferencePrice -> INITIAL_REVIEW_MANUALLY_VERIFIED
                initialReviewCompleted -> INITIAL_REVIEW_MANUALLY_REJECTED
                initialReviewBypassStatus == MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED -> INITIAL_REVIEW_AUTO_REJECTED
                else -> null
            }

        fun toLogDetails(): Map<String, Any> = mapOf(
            "initialReviewCompleted" to initialReviewCompleted,
            "qaReviewCompleted" to qaReviewCompleted,
            "initialReviewBypassStatus" to (initialReviewBypassStatus?.name ?: "NONE"),
            "brandMatchConfirmed" to brandMatchConfirmed,
            "referencePriceMatch" to referencePriceMatch.toString(),
        )
    }

    private class RemovedQueueEntries {
        val priceTokens: MutableSet<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> = mutableSetOf()
        val itemTokens: MutableSet<Token<MSRP_REVIEW_ITEM>> = mutableSetOf()
    }

    private data class QueueRemoval(
        val dbItemOption: DbMsrpReviewItemProductOption,
        val dbItem: DbMsrpReviewItem,
        val dbAudit: DbMsrpReviewAudit,
        val deleteItem: Boolean,
        val deleteAudit: Boolean,
        val clearAuditEscalationFlag: Boolean,
    )

    private data class RowResult(
        val outcome: RowOutcome,
        val reviewOutcome: ProductUniverseProductOptionPriceReviewStatus?,
        val queueRemoval: QueueRemoval?,
    )

    private enum class RowOutcome {
        MOVED_TO_PENDING,
        MOVED_TO_INVALID,
        SKIPPED_NO_MATCH,
        SKIPPED_MULTIPLE_MATCHES,
    }
}
