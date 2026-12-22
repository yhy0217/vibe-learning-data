package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_SELECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_NOT_SAMPLED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_SAMPLED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.STALE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

// Kept at or below the persistence layer's IN-clause warning threshold so each chunk locks
// in a single query without tripping the large-IN warning.
private const val FOR_UPDATE_CHUNK_SIZE = 100
private const val STALE_REASON = "aged_out_past_pending_lookback_window"
private const val APPEAL_ALL_PAGE_SIZE = 500
private const val APPEAL_ALL_APPEAL_REASON = "brand_level_appeal_all"
private const val BRAND_BATCH_CHUNK_SIZE = 250
private const val CREATE_SKIPPED_MESSAGE = "msrp_issue_create_skipped"

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)
private val slowLogger = SlowLogger(logger)

/**
 * The single write boundary for [DbCatalogProductUniverseProductOptionPrice] rows: intent-revealing
 * methods that validate via [MsrpMispricingIssueValidator] and delegate state changes to
 * [MsrpMispricingIssueTransitioner]. Pass a [WriteSession] to join a unit of work, or omit it.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpMispricingIssueService @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val settings: Settings,
    private val dbPriceFactory: DbCatalogProductUniverseProductOptionPrice.Factory,
    private val transitioner: MsrpMispricingIssueTransitioner,
    private val validator: MsrpMispricingIssueValidator,
    private val cooldownGate: MsrpIssueCooldownGate,
) {
    /**
     * Creates a mispricing issue from a validated [MsrpMispricingIssue] and returns the new row's
     * token, or `null` when [MsrpMispricingIssueValidator] finds a reason to skip it.
     */
    fun create(
        issue: MsrpMispricingIssue,
        session: WriteSession? = null,
        skipCooldownCheck: Boolean = false,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>? =
        when (val outcome = createOrSkip(issue, session, skipCooldownCheck)) {
            is MsrpMispricingIssueCreateOutcome.Created -> outcome.token
            is MsrpMispricingIssueCreateOutcome.Skipped -> null
        }

    /**
     * Same as [create], but returns why the issue was skipped instead of `null`, for callers that
     * report skip reasons.
     */
    fun createOrSkip(
        issue: MsrpMispricingIssue,
        session: WriteSession? = null,
        skipCooldownCheck: Boolean = false,
    ): MsrpMispricingIssueCreateOutcome = inSession(session) { writeSession ->
        val skipReason = validator.validateOnCreate(writeSession, issue, skipCooldownCheck)
        if (skipReason != null) {
            logCreateSkipped(issue, skipReason)
            return@inSession MsrpMispricingIssueCreateOutcome.Skipped(skipReason)
        }
        val token = insert(writeSession, issue)
        if (!skipCooldownCheck) cooldownGate.recordCreated(writeSession, listOf(issue))
        MsrpMispricingIssueCreateOutcome.Created(token)
    }

    /**
     * Decides, without writing anything, which of a brand's [issues] would be created and why the
     * rest would be skipped. The decisions match calling [create] for each issue in order, except that the
     * cooldown gate always enforces.
     */
    fun planBrandBatch(
        brandToken: Token<BRAND>,
        issues: List<MsrpMispricingIssue>,
    ): List<PlannedMsrpMispricingIssue> = transactor.callPrimaryReadOnly { session ->
        planBrandBatch(session, brandToken, issues)
    }

    /**
     * Creates a brand's [issues] in chunks of a few hundred per transaction and returns how many were
     * created and skipped, plus the issues still open for the batch. Each chunk logs one summary line
     * with [runId] once it commits, plus a throttled sample of skips caused by invalid input. Running it
     * again skips every issue that has a canonical crawl token as a duplicate; like [create], issues
     * without one are not deduplicated.
     */
    fun ingestBrandBatch(
        brandToken: Token<BRAND>,
        runId: String,
        issues: List<MsrpMispricingIssue>,
    ): MsrpMispricingIssueBatchIngestion {
        val ingestedChunks = issues.chunked(BRAND_BATCH_CHUNK_SIZE).map { chunk ->
            val ingestedChunk = transactor.callPrimary { session ->
                val chunkPlan = planBrandBatch(session, brandToken, chunk)
                val openDuplicates = findOpenDuplicates(session, chunkPlan)
                for ((issue, skipReason) in chunkPlan) {
                    if (skipReason == null) insert(session, issue)
                }
                IngestedChunk(chunkPlan, openDuplicates)
            }
            logChunkIngested(brandToken, runId, ingestedChunk.plannedIssues)
            ingestedChunk
        }
        val plannedIssues = ingestedChunks.flatMap { it.plannedIssues }
        return MsrpMispricingIssueBatchIngestion(
            summary = MsrpMispricingIssueBatchSummary.from(plannedIssues),
            plannedIssues = plannedIssues,
            openIssues = plannedIssues.filter { it.skipReason == null }.map { it.issue } +
                ingestedChunks.flatMap { it.openDuplicates },
        )
    }

    private fun findOpenDuplicates(
        session: ReadSession,
        plannedChunk: List<PlannedMsrpMispricingIssue>,
    ): List<MsrpMispricingIssue> {
        val duplicates = plannedChunk
            .filter { it.skipReason == MispricingIssueCreateSkipReason.DuplicateIssue }
            .map { it.issue }
        if (duplicates.isEmpty()) return listOf()
        val openIssueKeys = ProductUniverseProductOptionPriceQueries.findExistingProductOptionAndCanonicalCrawlTokens(
            session = session,
            productOptionAndCanonicalCrawlTokens = duplicates.mapNotNull { it.issueKey },
            statuses = MsrpMispricingIssueValidator.CREATION_STATUSES,
        )
        return duplicates.filter { it.issueKey in openIssueKeys }
    }

    private fun planBrandBatch(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issues: List<MsrpMispricingIssue>,
    ): List<PlannedMsrpMispricingIssue> {
        require(issues.all { it.brandToken == brandToken }) { "Every issue in a brand batch must belong to $brandToken" }
        return issues.zip(
            validator.validateBatchOnCreate(session, issues, cooldownGate.alwaysEnforceFor(issues)),
            ::PlannedMsrpMispricingIssue,
        )
    }

    private fun logChunkIngested(
        brandToken: Token<BRAND>,
        runId: String,
        plannedChunk: List<PlannedMsrpMispricingIssue>,
    ) {
        for ((issue, skipReason) in plannedChunk) {
            if (skipReason == null || !skipReason.isInvalidInput()) continue
            slowLogger.info(
                key = "msrp_issue_create_skipped_${skipReason.javaClass.simpleName}",
                messageSupplier = { CREATE_SKIPPED_MESSAGE },
                metadataSupplier = { createSkippedMetadata(issue, skipReason) + ("runId" to runId) },
            )
        }
        val chunkSummary = MsrpMispricingIssueBatchSummary.from(plannedChunk)
        logger.info(
            "msrp_brand_batch_chunk_ingested",
            mapOf(
                "runId" to runId,
                "brandToken" to brandToken.id,
                "createdCount" to chunkSummary.createdCount,
                "skippedCountByReason" to chunkSummary.skippedCountByReason,
            ),
        )
    }

    private fun MispricingIssueCreateSkipReason.isInvalidInput(): Boolean = when (this) {
        is MispricingIssueCreateSkipReason.InvalidInitialStatus,
        MispricingIssueCreateSkipReason.NonPositiveReferenceMsrp,
        MispricingIssueCreateSkipReason.MissingCanonicalCrawlToken,
        -> true
        MispricingIssueCreateSkipReason.BrandInWspCoolDown,
        is MispricingIssueCreateSkipReason.BrandProgramBlocked,
        MispricingIssueCreateSkipReason.DuplicateIssue,
        MispricingIssueCreateSkipReason.NoCurrentRetailPrice,
        is MispricingIssueCreateSkipReason.PriceNotAViolation,
        -> false
    }

    private fun logCreateSkipped(
        issue: MsrpMispricingIssue,
        skipReason: MispricingIssueCreateSkipReason,
    ) {
        logger.info(CREATE_SKIPPED_MESSAGE, createSkippedMetadata(issue, skipReason))
    }

    private fun createSkippedMetadata(
        issue: MsrpMispricingIssue,
        skipReason: MispricingIssueCreateSkipReason,
    ): Map<String, Any> = mapOf(
        "reason" to skipReason.toString(),
        "productOptionToken" to issue.productOptionToken.id,
        "canonicalCrawlToken" to (issue.canonicalCrawlToken ?: "null"),
        "referenceMsrpCents" to issue.referenceMsrpCents,
    )

    private fun insert(
        session: WriteSession,
        issue: MsrpMispricingIssue,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> =
        dbPriceFactory.create(
            session = session,
            productOptionToken = issue.productOptionToken,
            productToken = issue.productToken,
            brandToken = issue.brandToken,
            referenceMsrp = FaireMoney(amountCents = issue.referenceMsrpCents, currency = issue.currency),
            source = issue.source,
            issueType = issue.issueType,
            pageOptionToken = issue.pageOptionToken,
            canonicalCrawlToken = issue.canonicalCrawlToken,
            capturedAt = issue.capturedAt,
            status = issue.status,
            rankingScore = issue.rankingScore,
            isEgregious = issue.isEgregious,
            sourceUrl = issue.sourceUrl,
            sellerRelationship = issue.sellerRelationship,
            sourceProductOptionName = issue.sourceProductOptionName,
        ).token

    /** Auto-resolves the issue when the brand's retail price conforms to the reference MSRP. */
    fun resolve(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: String,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.transitionStatus(it, token, RESOLVED, reason) }

    /** Records the brand rejecting the flagged price (or an upheld appeal decision). */
    fun reject(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: String,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.transitionStatus(it, token, REJECTED, reason) }

    /** Records the brand appealing the flagged price. */
    fun appeal(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: String,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.transitionStatus(it, token, APPEALED, reason) }

    /** Marks an issue invalid once human review determines it is not a real mispricing. */
    fun markInvalid(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: String,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.transitionStatus(it, token, INVALID, reason) }

    /**
     * Returns the issue to [PENDING]: human review promoting a `REVIEW_REQUIRED` issue to active
     * enforcement, a rejected appeal decision bouncing it back for re-evaluation, or a [RESOLVED]
     * issue whose price stopped conforming again inside the enforcement window.
     */
    fun reopenToPending(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: String,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.transitionStatus(it, token, PENDING, reason) }

    /** Marks a price requiring review as queued for initial review. */
    fun selectForInitialReview(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        session: WriteSession? = null,
    ) = inSession(session) { transitioner.setReviewStatus(it, token, INITIAL_REVIEW_SELECTED) }

    /** Records whether a price not requiring review was sampled for QA review. */
    fun sampleForQaReview(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        sampled: Boolean,
        session: WriteSession? = null,
    ) = inSession(session) { writeSession ->
        transitioner.setReviewStatus(writeSession, token, if (sampled) QA_REVIEW_SAMPLED else QA_REVIEW_NOT_SAMPLED)
    }

    /**
     * Records the resolved outcome of an initial or QA review, e.g. from MSRP review writeback where
     * upstream decision logic produced the final status; [outcome] must be a review outcome status.
     */
    fun recordReviewOutcome(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        outcome: ProductUniverseProductOptionPriceReviewStatus,
        session: WriteSession? = null,
    ) = setValidatedReviewStatus(
        token = token,
        reviewStatus = outcome,
        allowedStatuses = MsrpMispricingIssueValidator.REVIEW_OUTCOME_STATUSES,
        requirement = "recordReviewOutcome requires a review outcome status",
        session = session,
    )

    /** Records why a price was skipped out of the review pipeline; [reason] must be a skip reason. */
    fun skipReview(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reason: ProductUniverseProductOptionPriceReviewStatus,
        session: WriteSession? = null,
    ) = setValidatedReviewStatus(
        token = token,
        reviewStatus = reason,
        allowedStatuses = MsrpMispricingIssueValidator.SKIP_REVIEW_STATUSES,
        requirement = "skipReview requires a skip reason",
        session = session,
    )

    private fun setValidatedReviewStatus(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus,
        allowedStatuses: Set<ProductUniverseProductOptionPriceReviewStatus>,
        requirement: String,
        session: WriteSession?,
    ) {
        require(reviewStatus in allowedStatuses) { "$requirement, got $reviewStatus" }
        inSession(session) { transitioner.setReviewStatus(it, token, reviewStatus) }
    }

    /**
     * Stamps [DbCatalogProductUniverseProductOptionPrice.readyForActionsAt] to now on the brand's
     * egregious PENDING issues that have not been stamped yet (no-op per row if already set).
     * Restricted to the pending-price lookback window and brand-facing sources.
     */
    fun stampReadyForActionsAt(
        brandToken: Token<BRAND>,
        session: WriteSession? = null,
    ) = inSession(session) { writeSession ->
        val now = clock.currentDateTime()
        val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        for (price in ProductUniverseProductOptionPriceQueries.findEgregiousPendingByBrandTokenWithoutReadyForActionsAt(
            session = writeSession,
            brandToken = brandToken,
            capturedAtCutoff = capturedAtCutoff,
        )) {
            price.stampReadyForActionsAt(writeSession, now)
        }
    }

    /**
     * The CSV backfill escape hatch: overwrites the row's fields from [issue], but requires an
     * explicit [actor] and logs the overwrite so free-form writes stay traceable.
     */
    fun applyBackfillUpdate(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        actor: MispricingBackfillActor,
        issue: MsrpMispricingIssue,
        session: WriteSession? = null,
    ) = inSession(session) { writeSession ->
        val dbIssue = transitioner.loadForUpdate(writeSession, token)
        logger.info(
            "msrp_issue_backfill_update",
            mapOf(
                "priceToken" to token.id,
                "actor" to actor.identifier,
                "status" to issue.status.name,
                "issueType" to issue.issueType.name,
                "source" to issue.source.name,
            ),
        )
        dbIssue.updateFieldsFromBackfill(
            session = writeSession,
            clock = clock,
            productToken = issue.productToken,
            brandToken = issue.brandToken,
            referenceMsrp = FaireMoney(amountCents = issue.referenceMsrpCents, currency = issue.currency),
            source = issue.source,
            issueType = issue.issueType,
            pageOptionToken = issue.pageOptionToken,
            capturedAt = issue.capturedAt,
            rankingScore = issue.rankingScore,
            isEgregious = issue.isEgregious,
            status = issue.status,
            sourceUrl = issue.sourceUrl,
            sellerRelationship = issue.sellerRelationship,
            sourceProductOptionName = issue.sourceProductOptionName,
        )
    }

    /**
     * Marks up to [maxRecords] aged-out issues STALE, oldest first, and returns how many were marked.
     * Each chunk is locked in one query and re-checked under that lock, so reruns are safe.
     */
    fun markStaleIssues(capturedAtCutoff: DateTime, maxRecords: Int): Int {
        if (maxRecords <= 0) return 0
        val candidateTokens = transactor.callPrimaryReadOnly { session ->
            ProductUniverseProductOptionPriceQueries.findStaleCandidateTokens(
                session = session,
                capturedAtCutoff = capturedAtCutoff,
                maxResults = maxRecords,
            )
        }

        var marked = 0
        for (chunk in candidateTokens.chunked(FOR_UPDATE_CHUNK_SIZE)) {
            marked += transactor.callPrimary { session ->
                var chunkMarked = 0
                val lockedIssues = ProductUniverseProductOptionPriceQueries.findByTokensForUpdate(session, chunk)
                for (issue in lockedIssues) {
                    val stale = isStale(
                        status = issue.status,
                        isEgregious = issue.isEgregious,
                        readyForActionsAt = issue.readyForActionsAt,
                        capturedAt = issue.capturedAt,
                        capturedAtCutoff = capturedAtCutoff,
                    )
                    if (!stale) continue

                    transitioner.transitionStatus(session, issue, STALE, STALE_REASON)
                    chunkMarked++
                }
                chunkMarked
            }
        }
        return marked
    }

    /**
     * Transitions every egregious PENDING OVERPRICED issue of the brand to [APPEALED] and returns
     * them. Non-egregious issues are not part of the appeal: they stay PENDING until the appeal
     * decision resolves them.
     */
    fun appealForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        val candidateTokens = mutableListOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        ProductUniverseProductOptionPriceQueries.doPaginatedEgregiousPendingTokensByBrandToken(
            session = session,
            brandToken = brandToken,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            pageSize = APPEAL_ALL_PAGE_SIZE,
        ) { page ->
            candidateTokens.addAll(page)
        }

        val egregiousIssues = candidateTokens.chunked(FOR_UPDATE_CHUNK_SIZE).flatMap { chunk ->
            ProductUniverseProductOptionPriceQueries.findByTokensForUpdate(session, chunk)
                .filter { it.status == PENDING && it.isEgregious == true }
        }
        requireRequest(egregiousIssues.isNotEmpty()) { "no egregious pending mispricing issues to appeal" }

        for (issue in egregiousIssues) {
            transitioner.transitionStatus(session, issue, APPEALED, APPEAL_ALL_APPEAL_REASON)
        }
        return egregiousIssues
    }

    private fun isStale(
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean?,
        readyForActionsAt: DateTime?,
        capturedAt: DateTime,
        capturedAtCutoff: DateTime,
    ): Boolean {
        if (status != PENDING) return false
        if (isEgregious == true) return false
        if (readyForActionsAt != null) return false
        return capturedAt.isBefore(capturedAtCutoff)
    }

    private fun <T> inSession(session: WriteSession?, block: (WriteSession) -> T): T {
        return if (session != null) block(session) else transactor.callPrimary { block(it) }
    }
}

/** Identifies the backfill path invoking [MsrpMispricingIssueService.applyBackfillUpdate] in logs. */
@JvmInline
internal value class MispricingBackfillActor(val identifier: String)

/** What [MsrpMispricingIssueService.createOrSkip] did with one issue. */
internal sealed interface MsrpMispricingIssueCreateOutcome {
    data class Created(val token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>) : MsrpMispricingIssueCreateOutcome

    data class Skipped(val reason: MispricingIssueCreateSkipReason) : MsrpMispricingIssueCreateOutcome
}

/** One issue of a brand batch and why it would be skipped, or a `null` [skipReason] when it would be created. */
internal data class PlannedMsrpMispricingIssue(
    val issue: MsrpMispricingIssue,
    val skipReason: MispricingIssueCreateSkipReason?,
)

/**
 * What [MsrpMispricingIssueService.ingestBrandBatch] did. [plannedIssues] is every issue in order with its
 * skip reason. [openIssues] are the issues it created plus the duplicates whose existing row is still in a
 * creation status, so a redelivered batch that already committed some rows still covers them.
 */
internal data class MsrpMispricingIssueBatchIngestion(
    val summary: MsrpMispricingIssueBatchSummary,
    val plannedIssues: List<PlannedMsrpMispricingIssue>,
    val openIssues: List<MsrpMispricingIssue>,
)

private data class IngestedChunk(
    val plannedIssues: List<PlannedMsrpMispricingIssue>,
    val openDuplicates: List<MsrpMispricingIssue>,
)

/** What a brand batch created and skipped, with skips counted by reason name. */
internal data class MsrpMispricingIssueBatchSummary(
    val createdCount: Int,
    val skippedCountByReason: Map<String, Int>,
) {
    companion object {
        fun from(plannedIssues: List<PlannedMsrpMispricingIssue>): MsrpMispricingIssueBatchSummary = MsrpMispricingIssueBatchSummary(
            createdCount = plannedIssues.count { it.skipReason == null },
            skippedCountByReason = plannedIssues.mapNotNull { it.skipReason }
                .groupingBy { it.javaClass.simpleName }
                .eachCount(),
        )
    }
}
