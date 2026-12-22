package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleKeepReason
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.WspCycleWriteOutcome
import com.faire.catalogs.pricing_parity.issue_cycle.service.isEnforcement
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealType
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.proto.product.PriceRegion
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val AUDIT_AGE_HOURS = 2
private const val DEADLINE_DAYS = 8
private const val ENFORCEMENT_COOLDOWN_DAYS = 90
private const val REMEDIATION_COOLDOWN_DAYS = 30
private const val EXEMPTION_DAYS = 365
private const val CLOSED_LOG = "msrp_batch_cycle_closed"
private const val KEPT_LOG = "msrp_batch_cycle_close_kept"
private const val SKIPPED_LOG = "msrp_batch_cycle_close_skipped"
private val ON = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON
private val SHADOW = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleServiceWspCloseTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: BrandPricingIssuesCycleService

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    private lateinit var brandToken: Token<BRAND>
    private lateinit var auditToken: Token<PRICING_VIOLATION_AUDIT>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
        auditToken = Token.generate<PRICING_VIOLATION_AUDIT>()
        TestErrorAppender.reset()
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle closes a remediating WSP cycle at the deadline and starts the cooldown there`() {
        val cycleToken = openWspCycle()
        val deadline = clock.currentDateTime().plusDays(DEADLINE_DAYS)
        stampDeadline(deadline)
        saveViolation(ViolationState.RESOLVED)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            WspCloseFields(
                windowEnd = deadline,
                closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = deadline,
                countAsViolation = false,
            ),
        )
        assertThat(cooldownExpirations()).isEqualTo(
            PricingProgram.entries.associateWith { program ->
                deadline.plusDays(if (program.isEnforcement()) ENFORCEMENT_COOLDOWN_DAYS else REMEDIATION_COOLDOWN_DAYS)
            },
        )
        assertThat(history().cooldownExpirations(clock.currentDateTime())).isEqualTo(cooldownExpirations())
        assertThat(takeLog(CLOSED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "cycleToken" to cycleToken.id,
                "program" to WSP_ENFORCEMENT.name,
                "reason" to BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE.name,
                "cooldownStartsAt" to deadline.toString(),
                "countAsViolation" to false,
                "mode" to ON.name,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle in shadow logs a WSP close and writes nothing`() {
        val cycleToken = openWspCycle()
        stampDeadline(clock.currentDateTime().plusDays(DEADLINE_DAYS))
        saveViolation(ViolationState.RESOLVED)
        val expirationsBefore = cooldownExpirations()

        service.closeBatchCycle(cycleToken, SHADOW)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
        assertThat(takeLog(CLOSED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "cycleToken" to cycleToken.id,
                "reason" to BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE.name,
                "mode" to SHADOW.name,
            ),
        )
    }

    @Test
    fun `closeBatchCycle run after the deadline closes a WSP cycle fixed before it at the deadline with a cooldown`() {
        val cycleToken = openWspCycle()
        val deadline = clock.currentDateTime().plusDays(1)
        stampDeadline(deadline)
        saveViolation(ViolationState.RESOLVED)
        clock.advance(2, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            WspCloseFields(
                windowEnd = deadline,
                closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
                cooldownStartsAt = deadline,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `closeBatchCycle closes a WSP cycle fixed after the deadline at the last fix without a cooldown`() {
        val cycleToken = openWspCycle()
        stampDeadline(clock.currentDateTime().plusDays(1))
        clock.advance(2, TimeUnit.DAYS)
        val fixedAt = clock.currentDateTime()
        saveViolation(ViolationState.RESOLVED)
        clock.advance(1, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            WspCloseFields(
                windowEnd = fixedAt,
                closeReason = BrandPricingIssueCycleCloseReason.POST_DEADLINE_REMEDIATE,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `closeBatchCycle closes a WSP cycle with no valid violations after outreach and ends the open-cycle block`() {
        val deadline = clock.currentDateTime().plusDays(DEADLINE_DAYS)
        val cycleToken = openWspCycle(deadlineAt = deadline)
        val now = clock.currentDateTime()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            WspCloseFields(
                windowEnd = now,
                closeReason = BrandPricingIssueCycleCloseReason.NO_VIOLATIONS,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
        assertThat(cooldownExpirations()).isEqualTo(PricingProgram.entries.associateWith { now })
        assertThat(blockedPrograms()).isEmpty()
        assertThat(history().blockedPrograms(now)).isEmpty()
    }

    @Test
    fun `closeBatchCycle keeps a WSP cycle with no violations until outreach`() {
        val cycleToken = openWspCycle()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(blockedPrograms()).containsExactlyInAnyOrderElementsOf(PricingProgram.entries)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle holds a WSP cycle for an open appeal past the deadline and closes at the denial`() {
        val cycleToken = openWspCycle()
        stampDeadline(clock.currentDateTime().plusDays(1))
        saveViolation(ViolationState.NEEDS_REVIEW)
        saveAppeal(appealDecision = null)
        clock.advance(2, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        service.closeBatchCycle(cycleToken, SHADOW)
        assertThat(takeLog(KEPT_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to BatchCycleKeepReason.APPEAL_OPEN.name),
        )

        val decidedAt = clock.currentDateTime()
        saveAppeal(appealDecision = AppealDecision.REJECTED, respondedAt = decidedAt)
        clock.advance(1, TimeUnit.HOURS)
        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            WspCloseFields(
                windowEnd = decidedAt,
                closeReason = BrandPricingIssueCycleCloseReason.APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = false,
            ),
        )
        assertThat(history().cooldownExpirations(clock.currentDateTime())).isEqualTo(cooldownExpirations())
    }

    @Test
    fun `closeBatchCycle never shortens a WSP exemption`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        val cycleToken = openWspCycle(deadlineAt = clock.currentDateTime().plusDays(DEADLINE_DAYS))
        val now = clock.currentDateTime()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(cooldownExpirations()).isEqualTo(
            PricingProgram.entries.associateWith { now } + (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
        assertThat(blockedPrograms()).containsExactly(WSP_ENFORCEMENT)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle skips a WSP cycle whose source audit is missing`() {
        val cycleToken = service.openCycleForWspAudit(
            brandToken = brandToken,
            auditToken = auditToken,
            windowStart = clock.currentDateTime().minusHours(AUDIT_AGE_HOURS),
        )!!

        service.closeBatchCycle(cycleToken, ON)

        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("Open WSP cycle source audit was not found")
        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        val skippedLog = TestWarningAppender.takeLastEntryContaining { it.message == SKIPPED_LOG }?.metadata
        assertThat(skippedLog).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to "MISSING_WSP_AUDIT"),
        )
    }

    private fun openWspCycle(deadlineAt: DateTime? = null): Token<BRAND_PRICING_ISSUE_CYCLE> {
        saveAudit(deadlineAt)
        val cycleToken = service.openCycleForWspAudit(
            brandToken = brandToken,
            auditToken = auditToken,
            windowStart = clock.currentDateTime().minusHours(AUDIT_AGE_HOURS),
        )!!
        if (deadlineAt != null) {
            stampDeadline(deadlineAt)
        }
        return cycleToken
    }

    private fun stampDeadline(deadlineAt: DateTime) {
        assertThat(
            service.stampWspCycleDeadline(brandToken = brandToken, auditToken = auditToken, deadlineAt = deadlineAt),
        ).isEqualTo(WspCycleWriteOutcome.APPLIED)
    }

    private fun saveAudit(deadlineAt: DateTime? = null) {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditEvent(
            token = auditToken,
            version = 1L,
            brandToken = brandToken,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = deadlineAt,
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

    private fun saveViolation(violationState: ViolationState) {
        val now = clock.currentDateTime()
        val event = ProductOptionPriceViolationEvent(
            token = Token.generate<PRODUCT_OPTION_PRICE_VIOLATION>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            priceRegion = PriceRegion.USA,
            resolvedAt = now.takeIf { violationState == ViolationState.RESOLVED },
            firstDelistedAt = null,
            resolutionType = null,
            violationState = violationState,
            targetPrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
            sourceProductLink = null,
            pricingViolationAuditToken = auditToken,
            createdAt = now,
            updatedAt = now,
        )
        saveReplicatedEntity { session ->
            val dbViolation = DbCatalogProductOptionPriceViolation()
            dbViolation.initialize(session, event)
            dbViolation.sync(event)
            session.save(dbViolation)
        }
    }

    private fun saveAppeal(appealDecision: AppealDecision?, respondedAt: DateTime? = null) {
        val now = clock.currentDateTime()
        val event = PricingViolationAuditAppealEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT_APPEAL>(),
            version = 1L,
            adminToken = null,
            pricingViolationAuditToken = auditToken,
            appealType = AppealType.OTHER,
            appealOtherNote = null,
            appealDecision = appealDecision,
            adminNote = null,
            respondedAt = respondedAt,
            appealResolutionReason = null,
            createdAt = now,
            updatedAt = now,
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

    private fun seedCooldown(expirations: Map<PricingProgram, DateTime>) {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = expirations.keys,
                cooldownExpirations = expirations,
            )
        }
    }

    private fun cooldownExpirations(): Map<PricingProgram, DateTime> {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)!!.cooldownExpirations
        }
    }

    private fun blockedPrograms(): Set<PricingProgram> {
        return transactor.callPrimaryReadOnly { session -> cooldownService.blockedPrograms(session, brandToken) }
    }

    private fun history(): BrandPricingIssueHistory {
        return transactor.callPrimaryReadOnly { session -> service.getHistory(session, brandToken) }
    }

    private fun closeFields(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): WspCloseFields {
        return transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, cycleToken)
            WspCloseFields(
                windowEnd = dbCycle.windowEnd,
                closeReason = dbCycle.closeReason,
                cooldownStartsAt = dbCycle.cooldownStartsAt,
                countAsViolation = dbCycle.countAsViolation,
            )
        }
    }

    private fun takeLog(message: String): Map<String, Any>? =
        TestInfoAppender.takeLastEntryContaining { it.message == message }?.metadata
}

private val OPEN_CLOSE_FIELDS = WspCloseFields(
    windowEnd = null,
    closeReason = null,
    cooldownStartsAt = null,
    countAsViolation = false,
)

private data class WspCloseFields(
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val cooldownStartsAt: DateTime?,
    val countAsViolation: Boolean,
)
