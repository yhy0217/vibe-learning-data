package com.faire.catalogs.pricing_parity.brand_admin

import com.faire.api.isForbidden
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.GetPricingParityBrandSummaryAction
import com.faire.catalogs.pricing_parity.brand_admin.service.PricingParityBrandSummaryService
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppealsLoader
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.RepeatViolatorEvaluator
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealType
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.admin.CycleAppeal
import com.faire.proto.pricing_parity.admin.CycleIssueStatusEnum.CycleIssueStatus
import com.faire.proto.pricing_parity.admin.CycleSource
import com.faire.proto.pricing_parity.admin.EnforcementBlock
import com.faire.proto.pricing_parity.admin.GetPricingParityBrandSummaryResponse
import com.faire.proto.pricing_parity.admin.PricingProgramEnum
import com.faire.proto.pricing_parity.admin.StatusCount
import com.faire.proto.pricing_parity.admin.StrikeRule
import com.faire.proto.pricing_parity.admin.StrikeSummary
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.Days
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [MANAGE_PRICING_PARITY_VIOLATIONS]"
private val ALL_PROGRAMS = listOf(
    PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.AMAZON_ENFORCEMENT,
    PricingProgramEnum.PricingProgram.OVERPRICE_REMEDIATION,
    PricingProgramEnum.PricingProgram.UNDERPRICE_REMEDIATION,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetPricingParityBrandSummaryActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var cycleService: BrandPricingIssuesCycleService

    @Inject
    private lateinit var repeatViolatorEvaluator: RepeatViolatorEvaluator

    private lateinit var brand: BrandEvent
    private lateinit var admin: AdminUserTester
    private lateinit var now: DateTime

    @BeforeEach
    fun setUp() {
        brand = serviceEventFixture.createBrand()
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS))
        now = clock.currentDateTime().withMillisOfSecond(0)
        clock.setNow(now)
    }

    @Test
    fun `a brand with no cycles has nothing open, nothing blocking and no strikes, whatever other brands have`() {
        val otherBrandToken = serviceEventFixture.createBrand().token
        val otherBrandCycleTokens = listOf(
            createCycle(PricingProgram.MSRP_ENFORCEMENT, windowEnd = null, brandToken = otherBrandToken),
            createCycle(
                PricingProgram.WSP_ENFORCEMENT,
                windowEnd = now.minusDays(20),
                countAsViolation = true,
                brandToken = otherBrandToken,
            ),
        )
        grantExemption(otherBrandToken, expiresAt = now.plusDays(100))

        val summary = admin.getSummary()

        assertThat(summary.openCycle).isNull()
        assertThat(summary.blocks).isEmpty()
        assertThat(summary.unlinkedAppeals).isEmpty()
        assertThat(summary.strikes).containsExactly(
            StrikeSummary(
                program = PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT,
                strikeCount = 0L,
                rule = strikeRule(threshold = 3L, PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT),
            ),
            StrikeSummary(
                program = PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
                strikeCount = 0L,
                rule = strikeRule(
                    threshold = 5L,
                    PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
                    PricingProgramEnum.PricingProgram.AMAZON_ENFORCEMENT,
                ),
            ),
        )
        assertThat(summary.toString()).doesNotContain(*otherBrandCycleTokens.map { it.id }.toTypedArray())
    }

    @Test
    fun `an open MSRP cycle is returned with its issue counts and catalog share, and blocks every program`() {
        val deadline = now.plusDays(7)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now.minusDays(1),
            actionDeadlineAt = deadline,
            firstCaptureAt = now.minusDays(3),
            lastCaptureAt = now.minusDays(2),
        )
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.RESOLVED)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.REJECTED)
        createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING, brandToken = serviceEventFixture.createBrand().token)

        val summary = admin.getSummary()

        val cycle = summary.openCycle!!
        with(cycle) {
            assertThat(token).isEqualTo(cycleToken.id)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(program).isEqualTo(PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT)
            assertThat(isOpen).isTrue()
            assertThat(windowStart).isEqualTo(now.minusDays(1).millis)
            assertThat(windowEnd).isNull()
            assertThat(closeReason).isNull()
            assertThat(countsAsStrike).isNull()
            assertThat(actionDeadlineAt).isEqualTo(deadline.millis)
            assertThat(hasOpenAppeal).isFalse()
        }
        assertThat(cycle.source).isEqualTo(
            CycleSource(firstCapturedAt = now.minusDays(3).millis, lastCapturedAt = now.minusDays(2).millis),
        )
        with(cycle.issueCounts!!) {
            assertThat(totalCount).isEqualTo(4L)
            assertThat(openCount).isEqualTo(2L)
            assertThat(countsByStatus).containsExactlyInAnyOrder(
                StatusCount(status = CycleIssueStatus.ACTION_REQUIRED, count = 2L),
                StatusCount(status = CycleIssueStatus.RESOLVED, count = 1L),
                StatusCount(status = CycleIssueStatus.DISMISSED, count = 1L),
            )
        }
        with(cycle.catalogShare!!) {
            assertThat(violatingProductCount).isEqualTo(3L)
            assertThat(strikeThresholdShare).isEqualTo(0.2)
            assertThat(asOf).isEqualTo(now.millis)
            assertThat(isFrozen).isFalse()
        }
        assertThat(summary.blocks).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.OPEN_CYCLE,
                programs = ALL_PROGRAMS,
                cycleToken = cycleToken.id,
            ),
        )
    }

    @Test
    fun `an MSRP appeal outside every cycle's window is unlinked, and one in the open cycle's window holds it`() {
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = now.minusDays(1),
        )
        val issueToken = createMsrpIssue(ProductUniverseProductOptionPriceStatus.PENDING)
        val appealBeforeWindow = createMsrpAppeal(createdAt = now.minusDays(3), linkedPriceToken = issueToken)

        val pendingSummary = admin.getSummary()

        assertThat(pendingSummary.openCycle!!.hasOpenAppeal).isFalse()
        assertThat(pendingSummary.unlinkedAppeals).containsExactly(
            CycleAppeal(
                program = PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT,
                msrpAppealToken = appealBeforeWindow.id,
                status = CycleAppeal.Status.PENDING,
                productOptionCount = 1L,
                decidedProductOptionCount = 0L,
                createdAt = now.minusDays(3).millis,
            ),
        )

        decideMsrpAppeal(appealBeforeWindow)
        createMsrpAppeal(createdAt = now, linkedPriceToken = null)

        val heldSummary = admin.getSummary()

        assertThat(heldSummary.openCycle!!.hasOpenAppeal).isTrue()
        with(heldSummary.unlinkedAppeals.single()) {
            assertThat(msrpAppealToken).isEqualTo(appealBeforeWindow.id)
            assertThat(status).isEqualTo(CycleAppeal.Status.REJECTED)
            assertThat(decidedAt).isEqualTo(now.millis)
        }
    }

    @Test
    fun `a WSP cycle has an open appeal while any appeal on its source audit is undecided`() {
        val auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        saveAudit(auditToken)
        cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = now.minusDays(5),
            sourceAuditToken = auditToken,
        )
        saveWspAppeal(auditToken, AppealDecision.REJECTED, createdAt = now.minusDays(1))

        assertThat(admin.getSummary().openCycle!!.hasOpenAppeal).isFalse()

        saveWspAppeal(auditToken, AppealDecision.APPEAL_DECISION_UNKNOWN, createdAt = now)

        assertThat(admin.getSummary().openCycle!!.hasOpenAppeal).isTrue()
    }

    @Test
    fun `a stored cooldown that outlasts the latest closed cycle's cooldown still blocks`() {
        val enforcementClosedAt = now.minusDays(75)
        val enforcementCycleToken = createCycle(
            PricingProgram.MSRP_ENFORCEMENT,
            windowEnd = enforcementClosedAt,
            cooldownStartsAt = enforcementClosedAt,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )
        val remediationClosedAt = enforcementClosedAt.plusDays(40)
        createCycle(
            PricingProgram.OVERPRICE_REMEDIATION,
            windowEnd = remediationClosedAt,
            cooldownStartsAt = remediationClosedAt,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )
        transactor.callPrimary { session ->
            cooldownService.startCooldownsFor(session, brand.token, PricingProgram.MSRP_ENFORCEMENT, enforcementClosedAt)
            cooldownService.startCooldownsFor(session, brand.token, PricingProgram.OVERPRICE_REMEDIATION, remediationClosedAt)
        }

        assertThat(admin.getSummary().blocks).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ALL_PROGRAMS.take(3),
                expiresAt = enforcementClosedAt.plusDays(90).millis,
                cycleToken = enforcementCycleToken.id,
            ),
        )
    }

    @Test
    fun `an active exemption shows alongside the cooldown of the cycle that closed before it`() {
        val closedAt = now.minusDays(10)
        val closedCycleToken = createCycle(
            PricingProgram.MSRP_ENFORCEMENT,
            windowEnd = closedAt,
            cooldownStartsAt = closedAt,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
        )
        val exemptionExpiresAt = now.plusDays(120)
        grantExemption(brand.token, expiresAt = exemptionExpiresAt)

        val summary = admin.getSummary()

        assertThat(summary.openCycle).isNull()
        assertThat(summary.blocks).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.ADMIN_EXEMPTION,
                programs = ALL_PROGRAMS,
                expiresAt = exemptionExpiresAt.millis,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ALL_PROGRAMS.drop(3),
                expiresAt = closedAt.plusDays(30).millis,
                cycleToken = closedCycleToken.id,
            ),
            EnforcementBlock(
                type = EnforcementBlock.Type.CLOSED_CYCLE_COOLDOWN,
                programs = ALL_PROGRAMS.take(3),
                expiresAt = closedAt.plusDays(90).millis,
                cycleToken = closedCycleToken.id,
            ),
        )
    }

    @Test
    fun `a repeat violator's strikes list the counted cycles most recent first, with Amazon in the MSRP rule`() {
        val wspStrikes = listOf(5, 40, 200).map { daysAgo ->
            createCycle(PricingProgram.WSP_ENFORCEMENT, windowEnd = now.minusDays(daysAgo), countAsViolation = true)
        }
        createCycle(PricingProgram.WSP_ENFORCEMENT, windowEnd = now.minusDays(30), countAsViolation = false)
        createCycle(PricingProgram.WSP_ENFORCEMENT, windowEnd = now.minusMonths(20), countAsViolation = true)
        val msrpStrike = createCycle(PricingProgram.MSRP_ENFORCEMENT, windowEnd = now.minusDays(60), countAsViolation = true)
        val amazonStrike = createCycle(
            PricingProgram.AMAZON_ENFORCEMENT,
            windowEnd = now.minusDays(50),
            countAsViolation = true,
        )
        createCycle(PricingProgram.OVERPRICE_REMEDIATION, windowEnd = now.minusDays(20), countAsViolation = true)

        val strikes = admin.getSummary().strikes

        assertThat(strikes.map { it.program to it.strikeCount }).containsExactly(
            PricingProgramEnum.PricingProgram.WSP_ENFORCEMENT to 3L,
            PricingProgramEnum.PricingProgram.MSRP_ENFORCEMENT to 2L,
        )
        assertThat(strikes[0].strikeCycleTokens).containsExactlyElementsOf(wspStrikes.map { it.id })
        assertThat(strikes[0].strikeCount!!).isGreaterThanOrEqualTo(strikes[0].rule!!.threshold!!)
        assertThat(strikes[1].strikeCycleTokens).containsExactly(amazonStrike.id, msrpStrike.id)
        assertThat(strikes.map { it.rule!!.currentCountSince }).containsExactly(
            now.minusDays(200).millis,
            now.minusDays(60).millis,
        )
    }

    @Test
    fun `reads summary and appeals from the primary after granting an exemption`() {
        val exemptionExpiresAt = now.plusDays(120)
        grantExemption(brand.token, expiresAt = exemptionExpiresAt)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val service = PricingParityBrandSummaryService(
            transactor = primaryOnlyTransactor,
            clock = clock,
            cycleService = cycleService,
            cooldownService = cooldownService,
            repeatViolatorEvaluator = repeatViolatorEvaluator,
            appealsLoader = BrandCycleAppealsLoader(primaryOnlyTransactor),
        )

        val summary = service.getSummary(brand.token)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(2)
        assertThat(summary.blocks).containsExactly(
            EnforcementBlock(
                type = EnforcementBlock.Type.ADMIN_EXEMPTION,
                programs = ALL_PROGRAMS,
                expiresAt = exemptionExpiresAt.millis,
            ),
        )
    }

    @Test
    fun `is forbidden without the manage pricing parity violations capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.MANAGE_PRICING_PARITY_VIOLATIONS) {
            assertThatThrownBy { admin.getSummary() }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    private fun createCycle(
        program: PricingProgram,
        windowEnd: DateTime?,
        brandToken: Token<BRAND> = brand.token,
        cooldownStartsAt: DateTime? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        countAsViolation: Boolean = false,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = cycleTestHelper.createCycle(
        brandToken = brandToken,
        program = program,
        windowStart = (windowEnd ?: now).minusDays(14),
        windowEnd = windowEnd,
        cooldownStartsAt = cooldownStartsAt,
        closeReason = closeReason,
        countAsViolation = countAsViolation,
    )

    private fun createMsrpIssue(
        status: ProductUniverseProductOptionPriceStatus,
        brandToken: Token<BRAND> = brand.token,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> = priceTestHelper.createPricingIssueTokens(
        brandToken = brandToken,
        capturedAt = now.minusDays(2),
        status = status,
        isEgregious = true,
        readyForActionsAt = now.minusDays(1),
    ).single()

    private fun createMsrpAppeal(
        createdAt: DateTime,
        linkedPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>?,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        clock.setNow(createdAt)
        val appealToken = transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brand.token,
                userToken = Token.generate(),
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            )
            linkedPriceToken?.let { priceToken ->
                feedbackIssueFactory.create(
                    session = session,
                    mispricingResolutionFeedbackToken = feedback.token,
                    productUniverseProductOptionPriceToken = priceToken,
                )
            }
            appealFactory.create(
                session = session,
                brandToken = brand.token,
                mispricingResolutionFeedbackToken = feedback.token,
            ).token
        }
        clock.setNow(now)
        return appealToken
    }

    private fun decideMsrpAppeal(appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>) {
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByToken(session, appealToken).setDecision(
                session = session,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = Token.generate(),
                adminComment = null,
                decidedAt = now,
            )
        }
    }

    private fun saveAudit(auditToken: Token<PRICING_VIOLATION_AUDIT>) {
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brand.token,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = now.plusDays(7),
            dsPartition = now,
            impressionsRank = null,
            reviewState = PricingReviewState.BRAND_OUTREACH,
            brandOutreachSentAt = now,
            comment = "",
            thirdPartySource = null,
            verificationType = VerificationType.CROSS_PLATFORM,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = false,
            reviewSecondBatch = false,
            pricingVerifiedAt = null,
            numPricingReviewProductsIndicatingViolation = 1L,
            isSilent = false,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbAudit = DbCatalogPricingViolationAudit()
            dbAudit.initialize(session, event)
            dbAudit.sync(event)
            session.save(dbAudit)
        }
    }

    private fun saveWspAppeal(
        auditToken: Token<PRICING_VIOLATION_AUDIT>,
        appealDecision: AppealDecision,
        createdAt: DateTime,
    ) {
        val event = PricingViolationAuditAppealEvent(
            token = Token.generate(),
            version = 1L,
            adminToken = null,
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = appealDecision,
            adminNote = null,
            respondedAt = createdAt.takeUnless { appealDecision == AppealDecision.APPEAL_DECISION_UNKNOWN },
            appealResolutionReason = null,
            createdAt = createdAt,
            updatedAt = createdAt,
        )
        saveReplicatedEntity { session ->
            val dbAppeal = DbCatalogPricingViolationAuditAppeal()
            dbAppeal.initialize(session, event)
            dbAppeal.sync(event)
            session.save(dbAppeal)
        }
    }

    private fun saveReplicatedEntity(save: (WriteSession) -> Unit) {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-819") {
            transactor.callPrimary { session -> save(session) }
        }
    }

    private fun grantExemption(brandToken: Token<BRAND>, expiresAt: DateTime) {
        cooldownService.setExemption(
            brandToken = brandToken,
            programs = PricingProgram.entries.toSet(),
            expiresAt = expiresAt,
            actorUserToken = Token.generate(),
            reason = "Brand is renegotiating its pricing",
        )
    }

    private fun strikeRule(threshold: Long, vararg countedPrograms: PricingProgramEnum.PricingProgram): StrikeRule =
        StrikeRule(
            threshold = threshold,
            countedPrograms = countedPrograms.toList(),
            lookbackDays = Days.daysBetween(now.minusMonths(12), now).days.toLong(),
            countsFrom = 0L,
            currentCountSince = 0L,
        )

    private fun AdminUserTester.getSummary(): GetPricingParityBrandSummaryResponse =
        action<GetPricingParityBrandSummaryAction>().getPricingParityBrandSummary(brand.token)
}
