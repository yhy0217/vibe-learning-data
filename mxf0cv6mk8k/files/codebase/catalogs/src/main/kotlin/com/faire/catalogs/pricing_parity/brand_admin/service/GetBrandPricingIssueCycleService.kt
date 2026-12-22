package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppeals
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineFetcher
import com.faire.catalogs.pricing_parity.issue_cycle.service.hasActionDeadline
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.admin.DeadlineChange
import com.faire.proto.pricing_parity.admin.GetBrandPricingIssueCycleResponse
import com.faire.proto.pricing_parity.admin.PricingIssueCycle
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private data class ProgramEmailTypes(val outreach: Set<MsrpEmailType>, val reminders: Set<MsrpEmailType>)

private val ENFORCEMENT_EMAIL_TYPES = ProgramEmailTypes(
    outreach = setOf(MsrpEmailType.ENFORCEMENT_OUTREACH),
    reminders = setOf(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER),
)

private val EMAIL_TYPES_BY_PROGRAM: Map<PricingProgram, ProgramEmailTypes> = mapOf(
    PricingProgram.MSRP_ENFORCEMENT to ENFORCEMENT_EMAIL_TYPES,
    PricingProgram.AMAZON_ENFORCEMENT to ENFORCEMENT_EMAIL_TYPES,
    PricingProgram.OVERPRICE_REMEDIATION to ProgramEmailTypes(
        outreach = setOf(MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED),
        reminders = setOf(),
    ),
    PricingProgram.UNDERPRICE_REMEDIATION to ProgramEmailTypes(
        outreach = setOf(MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED),
        reminders = setOf(MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER),
    ),
)

/**
 * Builds one cycle's header, deadline and activity for the admin tab. A cycle of another brand is not found. Only MSRP
 * and Amazon enforcement cycles have a deadline: an open cycle shows the brand's effective enforcement deadline and a
 * closed one its stored deadline. The activity shows the deadline as set only once one was stored, never for a
 * deadline derived from the brand's pending issues.
 *
 * Loads the brand's appeals once with [BrandCycleAppealsLoader] for the cycle's appeals and appeal events, then reads
 * the database from the primary in one transaction, then reads the brand's email send history from DynamoDB and (for
 * direct, non-silent WSP audits with a catalog check) fetches the safe catalog check summary from the monolith after
 * that transaction ends.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetBrandPricingIssueCycleService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val brandCycleAppealsLoader: BrandCycleAppealsLoader,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
    private val catalogVerificationCheckFetcher: CatalogVerificationCheckFetcher,
) {
    fun get(
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    ): GetBrandPricingIssueCycleResponse {
        val deadlineChangesEnabled = settings.get(MSRP_ENFORCEMENT_DEADLINE_EXTENSIONS_ENABLED_261019) &&
            deadlineResolver.isStoredDeadlineReadEnabled()
        val appeals = brandCycleAppealsLoader.load(brandToken)
        val now = clock.currentDateTime()
        val stored = transactor.callPrimaryReadOnly { session ->
            loadStoredCycle(session, brandToken, cycleToken, appeals, now)
        }
        val cycleAppeals = appeals.appealsFor(cycleToken)
        val emailSends = loadEmailSends(brandToken, stored.program)
        val catalogCheck = stored.catalogCheckToken?.let(catalogVerificationCheckFetcher::fetchOrNull)
        val cycle = if (catalogCheck != null) {
            stored.cycle.copy(source = stored.cycle.source?.copy(catalogCheck = catalogCheck))
        } else {
            stored.cycle
        }

        val deadline = if (stored.program.hasActionDeadline()) {
            CycleDeadlineBuilder.build(
                now = now,
                isOpen = stored.windowEnd == null,
                currentDeadlineAt = stored.currentDeadlineAt,
                originalDeadlineAt = stored.originalDeadlineAt,
                changesOldestFirst = stored.deadlineChangesOldestFirst,
                deadlineChangesEnabled = deadlineChangesEnabled,
            )
        } else {
            null
        }
        val events = CycleActivityBuilder.build(
            CycleActivityInput(
                program = stored.program,
                windowStart = stored.windowStart,
                windowEnd = stored.windowEnd,
                closeReason = stored.closeReason,
                wspAuditToken = stored.wspAuditToken,
                wspIssueCount = stored.cycle.issueCounts?.totalCount ?: 0L,
                firstIngestion = stored.firstIngestion,
                ingestionRuns = stored.ingestionRuns,
                originalDeadlineAt = stored.storedOriginalDeadlineAt,
                deadlineChangesOldestFirst = stored.deadlineChangesOldestFirst,
                outreachEmailSentAts = emailSends.outreach + listOfNotNull(stored.wspOutreachSentAt),
                reminderEmailSentAts = emailSends.reminders,
                appeals = cycleAppeals,
            ),
        )
        return GetBrandPricingIssueCycleResponse(
            cycle = cycle,
            deadline = deadline,
            appeals = cycleAppeals.map { it.toAdminProto() },
            events = events,
        )
    }

    private fun loadStoredCycle(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        appeals: BrandCycleAppeals,
        now: DateTime,
    ): StoredCycle {
        val dbCycle = BrandPricingIssueCycleQueries.findByTokenOrNull(session, cycleToken)
            ?.takeIf { it.brandToken == brandToken }
            ?: throw notFound("Pricing issue cycle $cycleToken not found for brand $brandToken")
        val cycle = PricingIssueCycleBuilder.build(session, dbCycle, appeals, now)
        val wspAuditToken = cycle.source?.wspAuditToken?.toToken<PRICING_VIOLATION_AUDIT>()
        val sourceAudit = wspAuditToken?.let { CatalogPricingViolationAuditQueries.findByTokenOrNull(session, it) }
        val hasDeadline = dbCycle.program.hasActionDeadline()
        val extensions = if (hasDeadline) {
            BrandPricingIssueDeadlineExtensionQueries.findByCycleToken(
                session = session,
                cycleToken = dbCycle.token,
                maxResults = PricingEnforcementDeadlineFetcher.MAX_EXTENSIONS_PER_CYCLE,
            ).reversed()
        } else {
            listOf()
        }
        val changedByNames = UserQueries.findFullNamesByTokens(session, extensions.mapToSet { it.grantedByUserToken })
        val currentDeadlineAt = when {
            !hasDeadline -> null
            dbCycle.windowEnd == null -> deadlineResolver.deadlineFor(session, brandToken)?.deadlineAt
            else -> dbCycle.actionDeadlineAt
        }
        val oldestPreviousDeadlineAt = if (hasDeadline) {
            BrandPricingIssueDeadlineExtensionQueries.findOldestByCycleToken(session, dbCycle.token)?.previousDeadlineAt
        } else {
            null
        }
        return StoredCycle(
            cycle = cycle,
            program = dbCycle.program,
            windowStart = dbCycle.windowStart,
            windowEnd = dbCycle.windowEnd,
            closeReason = dbCycle.closeReason,
            wspAuditToken = wspAuditToken,
            wspOutreachSentAt = sourceAudit?.brandOutreachSentAt,
            catalogCheckToken = sourceAudit
                ?.takeIf { it.verificationType == VerificationType.DIRECT && !it.isSilent }
                ?.catalogVerificationCheckToken,
            firstIngestion = dbCycle.firstIngestion,
            ingestionRuns = dbCycle.metadata.msrpViolationBatchRunsByDagId.values.map { run ->
                CycleActivityInput.IngestionRun(ingestedAt = run.ingestedAt, issueCount = run.issueCount)
            },
            currentDeadlineAt = currentDeadlineAt,
            originalDeadlineAt = oldestPreviousDeadlineAt ?: currentDeadlineAt,
            storedOriginalDeadlineAt = oldestPreviousDeadlineAt ?: dbCycle.actionDeadlineAt?.takeIf { hasDeadline },
            deadlineChangesOldestFirst = extensions.map { extension ->
                DeadlineChange(
                    previousDeadlineAt = extension.previousDeadlineAt.millis,
                    newDeadlineAt = extension.newDeadlineAt.millis,
                    reason = extension.reason,
                    changedByUserToken = extension.grantedByUserToken.id,
                    changedByName = changedByNames[extension.grantedByUserToken],
                    createdAt = extension.createdAt.millis,
                )
            },
        )
    }

    private fun loadEmailSends(brandToken: Token<BRAND>, program: PricingProgram): EmailSends {
        val emailTypes = EMAIL_TYPES_BY_PROGRAM[program] ?: return EmailSends(outreach = listOf(), reminders = listOf())
        val sentInfo = msrpEmailSendTrackingService
            .getSentInfoByBrand(setOf(brandToken), emailTypes.outreach + emailTypes.reminders)[brandToken]
            ?: return EmailSends(outreach = listOf(), reminders = listOf())
        return EmailSends(
            outreach = emailTypes.outreach.flatMap { sentInfo.getSentAts(it) },
            reminders = emailTypes.reminders.flatMap { sentInfo.getSentAts(it) },
        )
    }

    private data class StoredCycle(
        val cycle: PricingIssueCycle,
        val program: PricingProgram,
        val windowStart: DateTime,
        val windowEnd: DateTime?,
        val closeReason: BrandPricingIssueCycleCloseReason?,
        val wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
        val wspOutreachSentAt: DateTime?,
        val catalogCheckToken: Token<CATALOG_VERIFICATION_CHECK>?,
        val firstIngestion: DateTime?,
        val ingestionRuns: List<CycleActivityInput.IngestionRun>,
        val currentDeadlineAt: DateTime?,
        /** Falls back to the effective deadline, as the deadline-change endpoint does. */
        val originalDeadlineAt: DateTime?,
        /** Falls back to the stored deadline column only, so the activity never shows a derived deadline. */
        val storedOriginalDeadlineAt: DateTime?,
        val deadlineChangesOldestFirst: List<DeadlineChange>,
    )

    private data class EmailSends(val outreach: List<DateTime>, val reminders: List<DateTime>)
}
