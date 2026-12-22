package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.client.BackfillConfig
import app.cash.backfila.client.Description
import app.cash.backfila.client.PrepareBackfillConfig
import app.cash.backfila.client.s3.S3DatasourceBackfill
import app.cash.backfila.client.s3.record.RecordStrategy
import app.cash.backfila.client.s3.record.Utf8StringNewlineStrategy
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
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
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * CSV-driven backfill that stamps initial-review and QA-review assignments onto existing
 * [DbMsrpReviewItem] rows.
 *
 * Each row independently assigns an initial reviewer and/or a QA reviewer: an empty reviewer
 * column is silently skipped, while a non-existent reviewer user, an escalated review, or an
 * already-completed review skips that assignment with a warning.
 *
 * Upload the CSV to the temp engineering S3 bucket. See [MsrpReviewAssignmentCsvReader.Column] for
 * the mandatory header and fixed column order.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@NotifyAfter("2027-07-01")
internal class MsrpReviewAssignmentBackfill @Inject constructor(
    private val clock: Clock,
    private val env: Env,
    private val transactor: Transactor,
) : S3DatasourceBackfill<String, MsrpReviewAssignmentBackfill.Parameters>() {

    override val recordStrategy: RecordStrategy<String> = Utf8StringNewlineStrategy()

    override fun getBucket(config: PrepareBackfillConfig<Parameters>): String {
        return S3Buckets.getTempEngineeringBucket(env)
    }

    override fun getPrefix(config: PrepareBackfillConfig<Parameters>): String {
        return config.parameters.csvFileName
    }

    override fun runBatch(records: List<String>, config: BackfillConfig<Parameters>) {
        val dataRecords = mutableListOf<String>()
        for (record in records) {
            if (MsrpReviewAssignmentCsvReader.isHeaderLine(record)) {
                MsrpReviewAssignmentCsvReader.validateHeader(record)
            } else {
                dataRecords.add(record)
            }
        }

        val rows = dataRecords.mapNotNull { MsrpReviewAssignmentCsvReader.parse(it) }
        if (rows.isEmpty()) return

        transactor.callPrimary { session ->
            val dbItemsByToken = MsrpReviewItemQueries.findByTokens(session, rows.map { it.reviewToken })
                .associateBy { it.token }

            val reviewerTokens = rows.flatMapTo(mutableSetOf()) {
                listOfNotNull(it.initialReviewerToken, it.qaReviewerToken)
            }
            val existingReviewerTokens = UserQueries.filterExistingTokens(session, reviewerTokens)

            for (row in rows) {
                applyAssignments(
                    session = session,
                    row = row,
                    dbItemsByToken = dbItemsByToken,
                    existingReviewerTokens = existingReviewerTokens,
                    dryRun = config.dryRun,
                )
            }
        }
    }

    private fun applyAssignments(
        session: WriteSession,
        row: MsrpReviewAssignmentCsvRow,
        dbItemsByToken: Map<Token<MSRP_REVIEW_ITEM>, DbMsrpReviewItem>,
        existingReviewerTokens: Set<Token<USER>>,
        dryRun: Boolean,
    ) {
        val dbItem = dbItemsByToken[row.reviewToken]
        if (dbItem == null) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: review item not found, skipping row",
                mapOf("reviewToken" to row.reviewToken.id),
            )
            return
        }

        val now = clock.currentDateTime()
        if (row.initialReviewerToken != null) {
            assignReviewer(
                session = session,
                dbItem = dbItem,
                reviewerToken = row.initialReviewerToken,
                existingReviewerTokens = existingReviewerTokens,
                now = now,
                dryRun = dryRun,
                phase = ReviewPhase.INITIAL,
                alreadyCompleted = dbItem.initialReviewCompletedAt != null,
            )
        }
        if (row.qaReviewerToken != null) {
            assignReviewer(
                session = session,
                dbItem = dbItem,
                reviewerToken = row.qaReviewerToken,
                existingReviewerTokens = existingReviewerTokens,
                now = now,
                dryRun = dryRun,
                phase = ReviewPhase.QA,
                alreadyCompleted = dbItem.qaReviewCompletedAt != null,
            )
        }
    }

    private fun assignReviewer(
        session: WriteSession,
        dbItem: DbMsrpReviewItem,
        reviewerToken: Token<USER>,
        existingReviewerTokens: Set<Token<USER>>,
        now: DateTime,
        dryRun: Boolean,
        phase: ReviewPhase,
        alreadyCompleted: Boolean,
    ) {
        val logData = mapOf("reviewToken" to dbItem.token.id, "reviewerToken" to reviewerToken.id)
        val skipReason = when {
            reviewerToken !in existingReviewerTokens -> "reviewer user not found"
            dbItem.isCurrentlyEscalated() -> "review item is escalated"
            alreadyCompleted -> "review already completed"
            else -> null
        }
        if (skipReason != null) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: skipping ${phase.label} assignment, $skipReason",
                logData,
            )
            return
        }
        if (dryRun) {
            logger.info(
                "MsrpReviewAssignmentBackfill dry run: would assign ${phase.label} reviewer",
                logData,
            )
            return
        }

        when (phase) {
            ReviewPhase.INITIAL -> {
                dbItem.initialReviewerToken = reviewerToken
                dbItem.initialReviewAssignedAt = now
            }
            ReviewPhase.QA -> {
                dbItem.qaReviewerToken = reviewerToken
                dbItem.qaReviewAssignedAt = now
            }
        }
        session.update(dbItem)
        logger.info(
            "MsrpReviewAssignmentBackfill: assigned ${phase.label} reviewer",
            logData,
        )
    }

    private enum class ReviewPhase(val label: String) {
        INITIAL("initial"),
        QA("qa"),
    }

    data class Parameters(
        @Description("Name of the CSV file in the temp engineering S3 bucket")
        val csvFileName: String,
    )
}
