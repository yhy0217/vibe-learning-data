package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.brand_penalty.jobs.EvaluateRepeatViolatorJob
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)
// Same safety cap as BrandPricingIssueCycleRefreshInputLoader when mapping cycles for getHistory.
private const val HISTORY_MAX_RESULTS = 100

/**
 * Brand cycle history and job-path refresh.
 *
 * [getHistory] is the read path: empty rows are empty history, not not-found.
 * [refreshCycle] is replica load → [BrandPricingIssueCycleRefreshCalculator.decide] → primary apply.
 * Only the open cycle is mutated; closed rows are not rewritten.
 * Closing a cycle through [refreshCycle] or [closeBatchCycle] publishes [EvaluateRepeatViolatorJob] in the same
 * transaction; the brands service is only called from that job.
 * [stampActionDeadline] fills an empty [DbBrandPricingIssueCycle.actionDeadlineAt] on an open
 * [MSRP_ENFORCEMENT] or [AMAZON_ENFORCEMENT] cycle with its earliest pending readyForActionsAt plus
 * [EGREGIOUS_RESOLUTION_DEADLINE_DAYS]. The refresh stamps a cycle when it opens one. A cycle opened
 * before outreach, as [openCycleForBatch] does, has no stamped issue yet, so outreach stamps it through
 * [stampOpenCycleActionDeadline]. A stored deadline is never overwritten, because it may be an extension.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val refreshInputLoader: BrandPricingIssueCycleRefreshInputLoader,
    private val cycleFactory: DbBrandPricingIssueCycle.Factory,
    private val cooldownService: BrandPricingIssueCooldownService,
    private val jobPublisher: JobPublisher,
) {
    fun getHistory(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): BrandPricingIssueHistory {
        val cycles = BrandPricingIssueCycleQueries.findByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = HISTORY_MAX_RESULTS,
        ).map { dbCycle -> BrandPricingIssueCycle.from(session, dbCycle) }
        return BrandPricingIssueHistory.from(cycles)
    }

    fun getOpenCycle(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): BrandPricingIssueCycle? {
        val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken) ?: return null
        return BrandPricingIssueCycle.from(session, dbOpen)
    }

    fun getOpenCyclesByBrandTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandPricingIssueCycle> {
        return BrandPricingIssueCycleQueries.findOpenByBrandTokens(session, brandTokens)
            .associate { dbOpen -> dbOpen.brandToken to BrandPricingIssueCycle.from(session, dbOpen) }
    }

    fun getOpenCycleWindowStartsWithActionDeadline(
        session: ReadSession,
        programs: Collection<PricingProgram>,
    ): Map<Token<BRAND>, DateTime> {
        return programs
            .flatMap { program ->
                BrandPricingIssueCycleQueries.findOpenWindowStartsWithActionDeadlineByProgram(session, program)
            }
            .associate { row -> row.brandToken to row.windowStart }
    }

    fun overrideActionDeadline(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        deadlineAt: DateTime,
    ) {
        dbCycle.actionDeadlineAt = deadlineAt
        moveCooldownBlock(session, dbCycle, to = deadlineAt)
        session.update(dbCycle)
    }

    fun stampActionDeadline(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        dryRun: Boolean = false,
    ): ActionDeadlineStamp {
        when (dbCycle.program) {
            MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT -> Unit
            WSP_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> return ActionDeadlineStamp.NOT_ENFORCEMENT
        }
        if (dbCycle.windowEnd != null) return ActionDeadlineStamp.NOT_OPEN
        if (dbCycle.actionDeadlineAt != null) return ActionDeadlineStamp.ALREADY_SET

        val firstOutreachAt = ProductUniverseProductOptionPriceQueries.findMinReadyForActionsAtAmongPendingByBrandToken(
            session = session,
            brandToken = dbCycle.brandToken,
            capturedAtCutoff = clock.currentDateTime().minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt()),
            readyForActionsAtFrom = dbCycle.windowStart,
        ) ?: return ActionDeadlineStamp.NO_STAMPED_ISSUE

        val actionDeadlineAt = firstOutreachAt.plusDays(settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS).toInt())
        if (!dryRun) {
            dbCycle.actionDeadlineAt = actionDeadlineAt
            moveCooldownBlock(session, dbCycle, to = actionDeadlineAt)
            session.update(dbCycle)
        }
        logger.info(
            "Stamped action deadline on brand pricing issue cycle",
            CustomLogDetails.metadata(
                "brandToken" to dbCycle.brandToken,
                "cycleToken" to dbCycle.token,
                "program" to dbCycle.program,
                "actionDeadlineAt" to actionDeadlineAt,
                "dryRun" to dryRun,
            ),
        )
        return ActionDeadlineStamp.STAMPED
    }

    fun stampOpenCycleActionDeadline(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken) ?: return@callPrimary
            stampActionDeadline(session, dbOpen)
        }
    }

    fun refreshCycle(brandToken: Token<BRAND>) {
        val input = transactor.callReplicaReadOnly { session ->
            refreshInputLoader.loadRefreshInput(session, brandToken)
        }
        val now = clock.currentDateTime()
        val decision = BrandPricingIssueCycleRefreshCalculator.decide(input, now)

        transactor.callPrimary { session ->
            applyDecision(session, brandToken, input, decision, now)
        }
    }

    fun openCycleForBatch(
        brandToken: Token<BRAND>,
        createdIssues: List<MsrpMispricingIssue>,
        dagId: String,
        run: MsrpViolationBatchRun,
        windowStart: DateTime? = null,
    ): Token<BRAND_PRICING_ISSUE_CYCLE>? {
        if (createdIssues.isEmpty()) {
            logBatchCycleNotOpened(brandToken, MsrpBatchCycleNotOpenedReason.NO_CREATED_ISSUES)
            return null
        }
        val programs = MsrpBatchCycleProgramResolver.programsByPriority(createdIssues)
        if (programs.isEmpty()) {
            logBatchCycleNotOpened(brandToken, MsrpBatchCycleNotOpenedReason.NO_PROGRAM)
            return null
        }

        val openedCycle = transactor.callPrimary { session ->
            openBatchCycle(session, brandToken, programs, createdIssues, dagId, run, windowStart)
        } ?: return null
        logger.info(
            "msrp_batch_cycle_opened",
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "cycleToken" to openedCycle.token.id,
                "program" to openedCycle.program.name,
                "cooldownBlockExpiresAt" to openedCycle.cooldownBlockExpiresAt.toString(),
            ),
        )
        return openedCycle.token
    }

    private fun openBatchCycle(
        session: WriteSession,
        brandToken: Token<BRAND>,
        programs: List<PricingProgram>,
        createdIssues: List<MsrpMispricingIssue>,
        dagId: String,
        run: MsrpViolationBatchRun,
        windowStart: DateTime?,
    ): OpenedBatchCycle? {
        val now = clock.currentDateTime()
        val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)
        if (dbOpen != null) {
            logBatchCycleNotOpened(
                brandToken = brandToken,
                reason = MsrpBatchCycleNotOpenedReason.OPEN_CYCLE_EXISTS,
                details = mapOf(
                    "program" to programs.first().name,
                    "openCycleToken" to dbOpen.token.id,
                    "openProgram" to dbOpen.program.name,
                ),
            )
            return null
        }

        val history = getHistory(session, brandToken)
        val eligiblePrograms = programs.filter { history.isEligibleFor(it, now) }
        if (eligiblePrograms.isEmpty()) {
            val cooldownExpirations = history.cooldownExpirations(now)
            logBatchCycleNotOpened(
                brandToken = brandToken,
                reason = MsrpBatchCycleNotOpenedReason.IN_COOLDOWN,
                details = mapOf(
                    "program" to programs.first().name,
                    "cooldownExpiresAtByProgram" to programs.associate { candidate ->
                        candidate.name to cooldownExpirations[candidate].toString()
                    },
                ),
            )
            return null
        }

        val blockedPrograms = cooldownService.blockedPrograms(session, brandToken)
        val program = eligiblePrograms.firstOrNull { it !in blockedPrograms }
        if (program == null) {
            logBatchCycleNotOpened(
                brandToken = brandToken,
                reason = MsrpBatchCycleNotOpenedReason.PROGRAM_BLOCKED,
                details = mapOf(
                    "program" to programs.first().name,
                    "blockedPrograms" to blockedPrograms.map { it.name }.sorted(),
                ),
            )
            return null
        }

        val cooldownBlockExpiresAt = OpenCycleCooldownCalculator.blockExpiresAt(program, now)
        val dbCycle = cycleFactory.create(
            session = session,
            brandToken = brandToken,
            program = program,
            windowStart = windowStart ?: now,
            computedAt = now,
            firstIngestion = windowStart ?: now,
            lastIngestion = now,
            firstCaptureAt = createdIssues.minOf { it.capturedAt },
            lastCaptureAt = createdIssues.maxOf { it.capturedAt },
            metadata = BrandPricingIssueCycleMetadata(
                cooldownBlockExpiresAt = cooldownBlockExpiresAt,
                msrpViolationBatchRunsByDagId = mapOf(dagId to run),
            ),
        )
        cooldownService.blockForOpenCycle(session, brandToken, cooldownBlockExpiresAt)
        return OpenedBatchCycle(
            token = dbCycle.token,
            program = program,
            cooldownBlockExpiresAt = cooldownBlockExpiresAt,
        )
    }

    fun closeBatchCycle(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        mode: MsrpBatchCycleCloseMode,
    ) {
        when (mode) {
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_UNKNOWN,
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_OFF,
            -> return
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW,
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON,
            -> Unit
        }
        val now = clock.currentDateTime()
        val replicaResult = transactor.callReplicaReadOnly { session ->
            decideBatchCycleCloseByToken(session, cycleToken, now)
        }
        val readResult = if (replicaResult == BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.NOT_FOUND)) {
            transactor.callPrimaryReadOnly { session -> decideBatchCycleCloseByToken(session, cycleToken, now) }
        } else {
            replicaResult
        }
        val result = if (
            mode == MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON &&
            (readResult as? BatchCycleCloseResult.Decided)?.decision is BatchCycleCloseDecision.Close
        ) {
            transactor.callPrimary { session -> closeBatchCycleOnPrimary(session, cycleToken, now) }
        } else {
            readResult
        }
        logBatchCycleCloseResult(cycleToken, result, mode)
    }

    private fun decideBatchCycleCloseByToken(
        session: ReadSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        now: DateTime,
    ): BatchCycleCloseResult =
        decideBatchCycleClose(session, BrandPricingIssueCycleQueries.findByTokenOrNull(session, cycleToken), now)

    private fun closeBatchCycleOnPrimary(
        session: WriteSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        now: DateTime,
    ): BatchCycleCloseResult {
        val dbCycle = BrandPricingIssueCycleQueries.findByTokenOrNullForUpdate(session, cycleToken)
        val result = decideBatchCycleClose(session, dbCycle, now)
        val decision = (result as? BatchCycleCloseResult.Decided)?.decision
        if (dbCycle != null && decision is BatchCycleCloseDecision.Close) {
            applyBatchCycleClose(session, dbCycle, decision.close, now)
        }
        return result
    }

    private fun decideBatchCycleClose(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle?,
        now: DateTime,
    ): BatchCycleCloseResult {
        if (dbCycle == null) {
            return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.NOT_FOUND)
        }
        if (dbCycle.windowEnd != null) {
            return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.NOT_OPEN)
        }
        val cooldownBlockExpiresAt = dbCycle.metadata.cooldownBlockExpiresAt
            ?: return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.NOT_BATCH_OPENED)
        val cycle = OpenBatchCycleSnapshot(
            program = dbCycle.program,
            windowStart = dbCycle.windowStart,
            firstCaptureAt = dbCycle.firstCaptureAt,
            actionDeadlineAt = dbCycle.actionDeadlineAt,
            cooldownBlockExpiresAt = cooldownBlockExpiresAt,
            countAsViolation = dbCycle.countAsViolation,
        )
        val input = when (dbCycle.program) {
            WSP_ENFORCEMENT -> {
                val sourceAuditToken = dbCycle.sourceAuditToken
                    ?: return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.MISSING_WSP_AUDIT)
                val wspInput = refreshInputLoader.loadBatchCycleCloseInput(
                    session = session,
                    brandToken = dbCycle.brandToken,
                    cycle = cycle,
                    lastCaptureAt = null,
                    sourceAuditToken = sourceAuditToken,
                )
                if (wspInput.wsp == null) {
                    return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.MISSING_WSP_AUDIT)
                }
                wspInput
            }
            MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION -> {
                val lastCaptureAt = dbCycle.lastCaptureAt
                if (cycle.firstCaptureAt == null || lastCaptureAt == null) {
                    return BatchCycleCloseResult.Skipped(MsrpBatchCycleCloseSkipReason.MISSING_BATCH_FIELDS)
                }
                refreshInputLoader.loadBatchCycleCloseInput(
                    session = session,
                    brandToken = dbCycle.brandToken,
                    cycle = cycle,
                    lastCaptureAt = lastCaptureAt,
                    sourceAuditToken = null,
                )
            }
        }
        return BatchCycleCloseResult.Decided(
            brandToken = dbCycle.brandToken,
            cycle = cycle,
            decision = BatchCycleCloseCalculator.decide(input, now),
        )
    }

    private fun applyBatchCycleClose(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        close: BrandPricingIssueCycleRefreshDecision.CloseOpenCycle,
        now: DateTime,
    ) {
        val cooldownBlockExpiresAt = dbCycle.metadata.cooldownBlockExpiresAt
        writeClose(session, dbCycle, close, now)
        if (cooldownBlockExpiresAt != null) {
            cooldownService.moveOpenCycleBlock(session, dbCycle.brandToken, from = cooldownBlockExpiresAt, to = now)
        }
        val cooldownStartsAt = close.cooldownStartsAt
        if (cooldownStartsAt != null) {
            cooldownService.startCooldownsFor(session, dbCycle.brandToken, dbCycle.program, cooldownStartsAt)
        }
    }

    private fun logBatchCycleCloseResult(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        result: BatchCycleCloseResult,
        mode: MsrpBatchCycleCloseMode,
    ) {
        val decided = when (result) {
            is BatchCycleCloseResult.Skipped -> {
                val details = CustomLogDetails.metadata(
                    "cycleToken" to cycleToken.id,
                    "reason" to result.reason.name,
                    "mode" to mode.name,
                )
                if (result.reason.isDataInconsistency) {
                    logger.warn("msrp_batch_cycle_close_skipped", details)
                } else {
                    logger.info("msrp_batch_cycle_close_skipped", details)
                }
                return
            }
            is BatchCycleCloseResult.Decided -> result
        }
        val logDetails = mapOf(
            "brandToken" to decided.brandToken.id,
            "cycleToken" to cycleToken.id,
            "program" to decided.cycle.program.name,
            "mode" to mode.name,
        )
        when (val decision = decided.decision) {
            is BatchCycleCloseDecision.Keep -> if (
                mode == MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW ||
                decision.reason == BatchCycleKeepReason.UNSUPPORTED_PROGRAM
            ) {
                logger.info(
                    "msrp_batch_cycle_close_kept",
                    CustomLogDetails.metadata(logDetails + ("reason" to decision.reason.name)),
                )
            }
            BatchCycleCloseDecision.StuckInReview -> logger.warn(
                "msrp_batch_cycle_stuck_in_review",
                CustomLogDetails.metadata(
                    logDetails + ("cooldownBlockExpiresAt" to decided.cycle.cooldownBlockExpiresAt.toString()),
                ),
            )
            is BatchCycleCloseDecision.Close -> logger.info(
                "msrp_batch_cycle_closed",
                CustomLogDetails.metadata(
                    logDetails + mapOf(
                        "reason" to decision.close.closeReason.name,
                        "windowEnd" to decision.close.windowEnd.toString(),
                        "countAsViolation" to decision.close.countAsViolation,
                    ) + listOfNotNull(decision.close.cooldownStartsAt?.let { "cooldownStartsAt" to it.toString() }),
                ),
            )
        }
    }

    fun openCycleForWspAudit(
        brandToken: Token<BRAND>,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        windowStart: DateTime,
    ): Token<BRAND_PRICING_ISSUE_CYCLE>? = transactor.callPrimary { session ->
        val dbCycles = BrandPricingIssueCycleQueries.findByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = HISTORY_MAX_RESULTS,
        )
        val dbAuditCycle = dbCycles.firstOrNull { it.isWspCycleFor(auditToken) }
        if (dbAuditCycle != null) {
            return@callPrimary dbAuditCycle.token
        }

        val history = BrandPricingIssueHistory.from(dbCycles.map { BrandPricingIssueCycle.from(session, it) })
        val openCycle = history.current
        if (openCycle != null) {
            logger.info(
                "wsp_cycle_not_opened",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "auditToken" to auditToken.id,
                    "reason" to "OPEN_CYCLE_EXISTS",
                    "openCycleToken" to openCycle.token.id,
                    "openProgram" to openCycle.program.name,
                ),
            )
            return@callPrimary null
        }

        val now = clock.currentDateTime()
        val cooldownSources = wspCooldownSources(session, brandToken, history, now)
        val cooldownBlockExpiresAt = OpenCycleCooldownCalculator.blockExpiresAt(WSP_ENFORCEMENT, now)
        val dbCycle = cycleFactory.create(
            session = session,
            brandToken = brandToken,
            program = WSP_ENFORCEMENT,
            windowStart = windowStart,
            computedAt = now,
            sourceAuditToken = auditToken.id,
            firstIngestion = now,
            lastIngestion = now,
            metadata = BrandPricingIssueCycleMetadata(cooldownBlockExpiresAt = cooldownBlockExpiresAt),
        )
        cooldownService.blockForOpenCycle(session, brandToken, cooldownBlockExpiresAt)
        if (cooldownSources.isNotEmpty()) {
            logger.info(
                "wsp_cycle_opened_in_cooldown",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "auditToken" to auditToken.id,
                    "cycleToken" to dbCycle.token.id,
                    "sources" to cooldownSources.map { it.name },
                ),
            )
        }
        dbCycle.token
    }

    private fun wspCooldownSources(
        session: ReadSession,
        brandToken: Token<BRAND>,
        history: BrandPricingIssueHistory,
        now: DateTime,
    ): List<WspCooldownSource> = buildList {
        if (!history.isEligibleFor(WSP_ENFORCEMENT, now)) {
            add(WspCooldownSource.HISTORY)
        }
        if (WSP_ENFORCEMENT in cooldownService.blockedPrograms(session, brandToken)) {
            add(WspCooldownSource.COOLDOWN_TABLE)
        }
    }

    fun stampWspCycleDeadline(
        brandToken: Token<BRAND>,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        deadlineAt: DateTime,
    ): WspCycleWriteOutcome = transactor.callPrimary { session ->
        val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)
        when {
            dbOpen == null -> WspCycleWriteOutcome.NO_OPEN_CYCLE
            !dbOpen.isOpenedForWspAudit(auditToken) -> WspCycleWriteOutcome.AUDIT_MISMATCH
            dbOpen.actionDeadlineAt?.isEqual(deadlineAt) == true -> WspCycleWriteOutcome.ALREADY_APPLIED
            else -> {
                requireRequest(deadlineAt.isAfter(dbOpen.windowStart)) {
                    "deadlineAt must be after the cycle's windowStart"
                }
                dbOpen.actionDeadlineAt = deadlineAt
                moveCooldownBlock(session, dbOpen, to = deadlineAt)
                session.update(dbOpen)
                WspCycleWriteOutcome.APPLIED
            }
        }
    }

    fun closeWspCycleWithNoViolations(
        brandToken: Token<BRAND>,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        windowEnd: DateTime,
    ): WspCycleWriteOutcome = transactor.callPrimary { session ->
        val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)
        when {
            dbOpen != null && dbOpen.isOpenedForWspAudit(auditToken) -> {
                requireRequest(!windowEnd.isBefore(dbOpen.windowStart)) {
                    "windowEnd must not be before the cycle's windowStart"
                }
                val now = clock.currentDateTime()
                dbOpen.windowEnd = windowEnd
                dbOpen.computedAt = now
                dbOpen.closeReason = BrandPricingIssueCycleCloseReason.NO_VIOLATIONS
                dbOpen.cooldownStartsAt = null
                dbOpen.countAsViolation = false
                moveCooldownBlock(session, dbOpen, to = now)
                session.update(dbOpen)
                WspCycleWriteOutcome.APPLIED
            }
            isWspCycleClosedWithNoViolations(session, brandToken, auditToken) -> WspCycleWriteOutcome.ALREADY_APPLIED
            dbOpen == null -> WspCycleWriteOutcome.NO_OPEN_CYCLE
            else -> WspCycleWriteOutcome.AUDIT_MISMATCH
        }
    }

    private fun DbBrandPricingIssueCycle.isWspCycleFor(auditToken: Token<PRICING_VIOLATION_AUDIT>): Boolean =
        program == WSP_ENFORCEMENT && sourceAuditToken == auditToken.id

    private fun DbBrandPricingIssueCycle.isOpenedForWspAudit(auditToken: Token<PRICING_VIOLATION_AUDIT>): Boolean =
        isWspCycleFor(auditToken) && metadata.cooldownBlockExpiresAt != null

    private fun isWspCycleClosedWithNoViolations(
        session: ReadSession,
        brandToken: Token<BRAND>,
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): Boolean = BrandPricingIssueCycleQueries.findByBrandTokenAndPrograms(
        session = session,
        brandToken = brandToken,
        programs = listOf(WSP_ENFORCEMENT),
        maxResults = HISTORY_MAX_RESULTS,
    ).any { it.isWspCycleFor(auditToken) && it.closeReason == BrandPricingIssueCycleCloseReason.NO_VIOLATIONS }

    private fun moveCooldownBlock(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        to: DateTime,
    ) {
        val from = dbCycle.metadata.cooldownBlockExpiresAt ?: return
        cooldownService.moveOpenCycleBlock(session, dbCycle.brandToken, from = from, to = to)
        dbCycle.metadata = dbCycle.metadata.copy(cooldownBlockExpiresAt = to)
    }

    private fun logBatchCycleNotOpened(
        brandToken: Token<BRAND>,
        reason: MsrpBatchCycleNotOpenedReason,
        details: Map<String, Any> = mapOf(),
    ) {
        logger.info(
            "msrp_batch_cycle_not_opened",
            CustomLogDetails.metadata(mapOf("brandToken" to brandToken.id, "reason" to reason.name) + details),
        )
    }

    private fun applyDecision(
        session: WriteSession,
        brandToken: Token<BRAND>,
        input: BrandPricingIssueCycleRefreshInput,
        decision: BrandPricingIssueCycleRefreshDecision,
        now: DateTime,
    ) {
        val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)
        when (decision) {
            BrandPricingIssueCycleRefreshDecision.NoWrite -> {
                if (dbOpen != null) {
                    stampLastScannedAt(session, dbOpen, now)
                }
                return
            }
            is BrandPricingIssueCycleRefreshDecision.OpenCycle -> {
                if (dbOpen != null) {
                    logger.warn(
                        "Skipping OpenCycle because a cycle is already open",
                        CustomLogDetails.metadata(
                            "brandToken" to brandToken,
                            "openCycleToken" to dbOpen.token,
                            "openProgram" to dbOpen.program,
                            "decisionProgram" to decision.program,
                        ),
                    )
                    return
                }

                val dbCycle = cycleFactory.create(
                    session = session,
                    brandToken = brandToken,
                    program = decision.program,
                    windowStart = decision.windowStart,
                    computedAt = now,
                    sourceAuditToken = decision.sourceAuditToken,
                    firstIngestion = decision.firstIngestion,
                    lastIngestion = decision.lastIngestion,
                    firstCaptureAt = decision.firstCaptureAt,
                    lastCaptureAt = decision.lastCaptureAt,
                )
                dbCycle.countAsViolation = decision.countAsViolation
                dbCycle.metadata = dbCycle.metadata.copy(lastScannedAt = now)
                session.update(dbCycle)
                stampActionDeadline(session, dbCycle)
                logger.info(
                    "Opened brand pricing issue cycle ${dbCycle.token} program=${decision.program} " +
                        "brand=$brandToken",
                )
            }
            is BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle -> {
                if (dbOpen == null) {
                    logOpenCycleDisappeared(brandToken, decision)
                    return
                }

                applyUpdate(session, dbOpen, decision, now)
            }
            is BrandPricingIssueCycleRefreshDecision.CloseOpenCycle -> {
                if (dbOpen == null) {
                    logOpenCycleDisappeared(brandToken, decision)
                    return
                }
                val lockedOpen = BrandPricingIssueCycleQueries.findByTokenForUpdate(session, dbOpen.token)
                if (lockedOpen.windowEnd != null) {
                    logOpenCycleDisappeared(brandToken, decision)
                    return
                }
                if (hasActionDeadlineChangedSinceDecision(lockedOpen.actionDeadlineAt, input)) {
                    logger.warn(
                        "Skipping CloseOpenCycle because the action deadline changed after the refresh decision",
                        CustomLogDetails.metadata(
                            "brandToken" to brandToken,
                            "openCycleToken" to lockedOpen.token,
                            "decidedActionDeadlineAt" to input.history.openCycle?.actionDeadlineAt.toString(),
                            "currentActionDeadlineAt" to lockedOpen.actionDeadlineAt.toString(),
                        ),
                    )
                    return
                }

                writeClose(session, lockedOpen, decision, now)
                logger.info(
                    "Closed brand pricing issue cycle ${lockedOpen.token} reason=${decision.closeReason} " +
                        "brand=$brandToken",
                )
            }
        }
    }

    private fun writeClose(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        close: BrandPricingIssueCycleRefreshDecision.CloseOpenCycle,
        now: DateTime,
    ) {
        dbCycle.windowEnd = close.windowEnd
        dbCycle.closeReason = close.closeReason
        dbCycle.cooldownStartsAt = close.cooldownStartsAt
        dbCycle.countAsViolation = close.countAsViolation
        dbCycle.computedAt = now
        dbCycle.metadata = dbCycle.metadata.copy(lastScannedAt = now)
        session.update(dbCycle)
        jobPublisher.publish(EvaluateRepeatViolatorJob(brandToken = dbCycle.brandToken))
    }

    private fun applyUpdate(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        decision: BrandPricingIssueCycleRefreshDecision.UpdateOpenCycle,
        now: DateTime,
    ) {
        dbCycle.computedAt = now
        dbCycle.countAsViolation = decision.countAsViolation
        dbCycle.metadata = dbCycle.metadata.copy(lastScannedAt = now)
        if (dbCycle.firstIngestion == null) {
            dbCycle.firstIngestion = decision.firstIngestion
        }
        dbCycle.lastIngestion = decision.lastIngestion
        if (dbCycle.firstCaptureAt == null) {
            dbCycle.firstCaptureAt = decision.firstCaptureAt
        }
        if (decision.lastCaptureAt != null) {
            dbCycle.lastCaptureAt = decision.lastCaptureAt
        }
        session.update(dbCycle)
    }

    private fun logOpenCycleDisappeared(
        brandToken: Token<BRAND>,
        decision: BrandPricingIssueCycleRefreshDecision,
    ) {
        logger.warn(
            "Skipping brand pricing issue cycle write because no cycle is open",
            CustomLogDetails.metadata(
                "brandToken" to brandToken,
                "decision" to decision::class.java.simpleName,
            ),
        )
    }

    private fun hasActionDeadlineChangedSinceDecision(
        current: DateTime?,
        input: BrandPricingIssueCycleRefreshInput,
    ): Boolean {
        if (!input.policy.isStoredDeadlineReadEnabled) return false
        val decided = input.history.openCycle?.actionDeadlineAt
        return if (current == null || decided == null) current != decided else !current.isEqual(decided)
    }

    private fun stampLastScannedAt(
        session: WriteSession,
        dbCycle: DbBrandPricingIssueCycle,
        now: DateTime,
    ) {
        dbCycle.metadata = dbCycle.metadata.copy(lastScannedAt = now)
        session.update(dbCycle)
    }
}

private data class OpenedBatchCycle(
    val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val program: PricingProgram,
    val cooldownBlockExpiresAt: DateTime,
)

private enum class MsrpBatchCycleNotOpenedReason {
    NO_CREATED_ISSUES,
    NO_PROGRAM,
    OPEN_CYCLE_EXISTS,
    IN_COOLDOWN,
    PROGRAM_BLOCKED,
}

private sealed interface BatchCycleCloseResult {
    data class Skipped(val reason: MsrpBatchCycleCloseSkipReason) : BatchCycleCloseResult

    data class Decided(
        val brandToken: Token<BRAND>,
        val cycle: OpenBatchCycleSnapshot,
        val decision: BatchCycleCloseDecision,
    ) : BatchCycleCloseResult
}

private enum class MsrpBatchCycleCloseSkipReason(val isDataInconsistency: Boolean) {
    NOT_FOUND(isDataInconsistency = true),
    NOT_OPEN(isDataInconsistency = false),
    NOT_BATCH_OPENED(isDataInconsistency = false),
    MISSING_BATCH_FIELDS(isDataInconsistency = true),
    MISSING_WSP_AUDIT(isDataInconsistency = true),
}

private enum class WspCooldownSource {
    HISTORY,
    COOLDOWN_TABLE,
}
