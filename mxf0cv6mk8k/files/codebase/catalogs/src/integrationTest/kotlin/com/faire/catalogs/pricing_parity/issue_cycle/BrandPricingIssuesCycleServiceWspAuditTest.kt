package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.WspCycleWriteOutcome
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.TimeUnit

private const val HISTORY_MAX_RESULTS = 100
private const val AUDIT_AGE_HOURS = 2
private const val ENFORCEMENT_BLOCK_DAYS = 14
private const val EXEMPTION_DAYS = 365
private const val DEADLINE_DAYS = 8
private const val OPENED_IN_COOLDOWN_LOG = "wsp_cycle_opened_in_cooldown"
private const val NOT_OPENED_LOG = "wsp_cycle_not_opened"
private val AUDIT_TOKEN: Token<PRICING_VIOLATION_AUDIT> = Token.generate<PRICING_VIOLATION_AUDIT>()
private val OTHER_AUDIT_TOKEN: Token<PRICING_VIOLATION_AUDIT> = Token.generate<PRICING_VIOLATION_AUDIT>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleServiceWspAuditTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: BrandPricingIssuesCycleService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
        TestInfoAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForWspAudit opens a WSP enforcement cycle bound to the audit`() {
        val now = clock.currentDateTime()

        val openedToken = openWspCycle()

        with(cycleSnapshots().single()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(WSP_ENFORCEMENT)
            assertThat(sourceAuditToken).isEqualTo(AUDIT_TOKEN.id)
            assertThat(windowStart).isEqualTo(now.minusHours(AUDIT_AGE_HOURS))
            assertThat(firstIngestion).isEqualTo(now)
            assertThat(lastIngestion).isEqualTo(now)
            assertThat(computedAt).isEqualTo(now)
            assertThat(actionDeadlineAt).isNull()
            assertThat(countAsViolation).isFalse()
            assertThat(firstCaptureAt).isNull()
            assertThat(lastCaptureAt).isNull()
            assertThat(windowEnd).isNull()
            assertThat(closeReason).isNull()
            assertThat(cooldownStartsAt).isNull()
            assertThat(metadata).isEqualTo(
                BrandPricingIssueCycleMetadata(cooldownBlockExpiresAt = now.plusDays(ENFORCEMENT_BLOCK_DAYS)),
            )
        }
        assertThat(takeLog(OPENED_IN_COOLDOWN_LOG)).isNull()
    }

    @Test
    fun `openCycleForWspAudit blocks every program for 14 days`() {
        openWspCycle()

        assertThat(cooldownExpirations())
            .isEqualTo(expirationsForAllPrograms(clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)))
    }

    @Test
    fun `openCycleForWspAudit returns the open cycle again for the same audit without a second row or block`() {
        val openedToken = openWspCycle()
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()
        clock.advance(1, TimeUnit.DAYS)

        assertThat(openWspCycle()).isEqualTo(openedToken)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `openCycleForWspAudit returns the closed cycle for the same audit without a new row or block`() {
        val closedCycleToken = createCycle(
            program = WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(2),
            windowEnd = clock.currentDateTime().minusDays(1),
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            sourceAuditToken = AUDIT_TOKEN,
        )
        val cyclesBefore = cycleSnapshots()

        assertThat(openWspCycle()).isEqualTo(closedCycleToken)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertNoCooldownRow()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForWspAudit opens nothing when a cycle for another WSP audit is open`() {
        val openCycleToken = createCycle(
            program = WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
            sourceAuditToken = OTHER_AUDIT_TOKEN,
        )

        assertWspCycleNotOpened(openCycleToken, WSP_ENFORCEMENT)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForWspAudit opens nothing when an MSRP cycle is open even with the same audit token`() {
        val openCycleToken = createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
            sourceAuditToken = AUDIT_TOKEN,
        )

        assertWspCycleNotOpened(openCycleToken, MSRP_ENFORCEMENT)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForWspAudit opens a cycle for a brand in a history cooldown and logs it`() {
        val cooldownStartsAt = clock.currentDateTime().minusDays(10)
        createCycle(
            program = WSP_ENFORCEMENT,
            windowStart = cooldownStartsAt.minusDays(14),
            windowEnd = cooldownStartsAt,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
            cooldownStartsAt = cooldownStartsAt,
        )

        val openedToken = openWspCycle()

        assertOpenedInCooldown(openedToken, source = "HISTORY")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForWspAudit opens a cycle for a brand blocked in the cooldown table and logs it`() {
        seedCooldown(mapOf(WSP_ENFORCEMENT to clock.currentDateTime().plusDays(3)))

        val openedToken = openWspCycle()

        assertOpenedInCooldown(openedToken, source = "COOLDOWN_TABLE")
    }

    @Test
    fun `openCycleForWspAudit keeps an exemption that outlasts the block`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))

        openWspCycle()

        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)) +
                (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
    }

    @Test
    fun `stampWspCycleDeadline stamps the deadline and moves the open-cycle block to it`() {
        openWspCycle()
        clock.advance(1, TimeUnit.DAYS)
        val deadlineAt = clock.currentDateTime().plusDays(DEADLINE_DAYS)

        assertThat(stampDeadline(deadlineAt)).isEqualTo(WspCycleWriteOutcome.APPLIED)

        with(openCycleSnapshot()) {
            assertThat(actionDeadlineAt).isEqualTo(deadlineAt)
            assertThat(metadata.cooldownBlockExpiresAt).isEqualTo(deadlineAt)
        }
        assertThat(cooldownExpirations()).isEqualTo(expirationsForAllPrograms(deadlineAt))
    }

    @Test
    fun `stampWspCycleDeadline moves the block again when the deadline changes`() {
        openWspCycle()
        stampDeadline(clock.currentDateTime().plusDays(DEADLINE_DAYS))
        val extendedDeadlineAt = clock.currentDateTime().plusDays(DEADLINE_DAYS * 2)

        assertThat(stampDeadline(extendedDeadlineAt)).isEqualTo(WspCycleWriteOutcome.APPLIED)

        with(openCycleSnapshot()) {
            assertThat(actionDeadlineAt).isEqualTo(extendedDeadlineAt)
            assertThat(metadata.cooldownBlockExpiresAt).isEqualTo(extendedDeadlineAt)
        }
        assertThat(cooldownExpirations()).isEqualTo(expirationsForAllPrograms(extendedDeadlineAt))
    }

    @Test
    fun `stampWspCycleDeadline returns ALREADY_APPLIED and writes nothing for the same deadline`() {
        openWspCycle()
        val deadlineAt = clock.currentDateTime().plusDays(DEADLINE_DAYS)
        stampDeadline(deadlineAt)
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()

        assertThat(stampDeadline(deadlineAt)).isEqualTo(WspCycleWriteOutcome.ALREADY_APPLIED)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `stampWspCycleDeadline rejects a deadline that is not after the window start and writes nothing`() {
        openWspCycle()
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()

        assertThatThrownBy { stampDeadline(cyclesBefore.single().windowStart) }
            .isBadRequest("deadlineAt must be after the cycle's windowStart")

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `stampWspCycleDeadline returns NO_OPEN_CYCLE and writes nothing when no cycle is open`() {
        assertThat(stampDeadline(clock.currentDateTime().plusDays(DEADLINE_DAYS)))
            .isEqualTo(WspCycleWriteOutcome.NO_OPEN_CYCLE)

        assertThat(cycleSnapshots()).isEmpty()
        assertNoCooldownRow()
    }

    @ParameterizedTest
    @EnumSource(MismatchedOpenCycle::class)
    fun `stampWspCycleDeadline returns AUDIT_MISMATCH and writes nothing when the open cycle is not the audit's`(
        mismatch: MismatchedOpenCycle,
    ) {
        createMismatchedOpenCycle(mismatch)
        val cyclesBefore = cycleSnapshots()

        assertThat(stampDeadline(clock.currentDateTime().plusDays(DEADLINE_DAYS)))
            .isEqualTo(WspCycleWriteOutcome.AUDIT_MISMATCH)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertNoCooldownRow()
    }

    @Test
    fun `stampWspCycleDeadline keeps an exemption that does not match the stored block`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        openWspCycle()
        val deadlineAt = clock.currentDateTime().plusDays(DEADLINE_DAYS)

        stampDeadline(deadlineAt)

        assertThat(cooldownExpirations())
            .isEqualTo(expirationsForAllPrograms(deadlineAt) + (WSP_ENFORCEMENT to exemptionExpiresAt))
    }

    @Test
    fun `closeWspCycleWithNoViolations closes the audit's cycle without a cooldown or a strike`() {
        openWspCycle()
        markOpenCycleAsViolation()
        clock.advance(1, TimeUnit.DAYS)
        val now = clock.currentDateTime()
        val requestedWindowEnd = now.minusHours(AUDIT_AGE_HOURS)

        assertThat(closeWithNoViolations(requestedWindowEnd)).isEqualTo(WspCycleWriteOutcome.APPLIED)

        with(cycleSnapshots().single()) {
            assertThat(windowEnd).isEqualTo(requestedWindowEnd)
            assertThat(computedAt).isEqualTo(now)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.NO_VIOLATIONS)
            assertThat(cooldownStartsAt).isNull()
            assertThat(countAsViolation).isFalse()
            assertThat(metadata.cooldownBlockExpiresAt).isEqualTo(now)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(PricingProgram.entries).allSatisfy { program ->
                assertThat(service.getHistory(session, brandToken).isEligibleFor(program, now)).isTrue()
            }
            assertThat(cooldownService.blockedPrograms(session, brandToken)).isEmpty()
        }
    }

    @Test
    fun `closeWspCycleWithNoViolations clears a block that was moved to the deadline`() {
        openWspCycle()
        stampDeadline(clock.currentDateTime().plusDays(DEADLINE_DAYS))
        clock.advance(1, TimeUnit.DAYS)

        closeWithNoViolations(clock.currentDateTime())

        assertThat(cooldownExpirations()).isEqualTo(expirationsForAllPrograms(clock.currentDateTime()))
        transactor.callPrimaryReadOnly { session ->
            assertThat(cooldownService.blockedPrograms(session, brandToken)).isEmpty()
        }
    }

    @Test
    fun `closeWspCycleWithNoViolations rejects a window end before the window start and writes nothing`() {
        openWspCycle()
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()

        assertThatThrownBy { closeWithNoViolations(cyclesBefore.single().windowStart.minusHours(1)) }
            .isBadRequest("windowEnd must not be before the cycle's windowStart")

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `closeWspCycleWithNoViolations returns ALREADY_APPLIED and writes nothing when the cycle is already closed`() {
        openWspCycle()
        closeWithNoViolations(clock.currentDateTime())
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()
        clock.advance(1, TimeUnit.DAYS)

        assertThat(closeWithNoViolations(clock.currentDateTime())).isEqualTo(WspCycleWriteOutcome.ALREADY_APPLIED)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `closeWspCycleWithNoViolations returns ALREADY_APPLIED when another cycle opened after the close`() {
        openWspCycle()
        closeWithNoViolations(clock.currentDateTime())
        clock.advance(1, TimeUnit.DAYS)
        service.openCycleForWspAudit(
            brandToken = brandToken,
            auditToken = OTHER_AUDIT_TOKEN,
            windowStart = clock.currentDateTime(),
        )
        val cyclesBefore = cycleSnapshots()
        val expirationsBefore = cooldownExpirations()

        assertThat(closeWithNoViolations(clock.currentDateTime())).isEqualTo(WspCycleWriteOutcome.ALREADY_APPLIED)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `closeWspCycleWithNoViolations returns NO_OPEN_CYCLE when the audit's cycle closed for another reason`() {
        createCycle(
            program = WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(2),
            windowEnd = clock.currentDateTime().minusDays(1),
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            sourceAuditToken = AUDIT_TOKEN,
        )
        val cyclesBefore = cycleSnapshots()

        assertThat(closeWithNoViolations(clock.currentDateTime())).isEqualTo(WspCycleWriteOutcome.NO_OPEN_CYCLE)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertNoCooldownRow()
    }

    @ParameterizedTest
    @EnumSource(MismatchedOpenCycle::class)
    fun `closeWspCycleWithNoViolations returns AUDIT_MISMATCH and writes nothing when the open cycle is not the audit's`(
        mismatch: MismatchedOpenCycle,
    ) {
        createMismatchedOpenCycle(mismatch)
        val cyclesBefore = cycleSnapshots()

        assertThat(closeWithNoViolations(clock.currentDateTime())).isEqualTo(WspCycleWriteOutcome.AUDIT_MISMATCH)

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertNoCooldownRow()
    }

    @Test
    fun `closeWspCycleWithNoViolations keeps an exemption that does not match the stored block`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        openWspCycle()
        clock.advance(1, TimeUnit.DAYS)

        closeWithNoViolations(clock.currentDateTime())

        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(clock.currentDateTime()) + (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
        transactor.callPrimaryReadOnly { session ->
            assertThat(cooldownService.blockedPrograms(session, brandToken)).containsExactly(WSP_ENFORCEMENT)
        }
    }

    private fun stampDeadline(deadlineAt: DateTime): WspCycleWriteOutcome = service.stampWspCycleDeadline(
        brandToken = brandToken,
        auditToken = AUDIT_TOKEN,
        deadlineAt = deadlineAt,
    )

    private fun closeWithNoViolations(windowEnd: DateTime): WspCycleWriteOutcome =
        service.closeWspCycleWithNoViolations(
            brandToken = brandToken,
            auditToken = AUDIT_TOKEN,
            windowEnd = windowEnd,
        )

    private fun markOpenCycleAsViolation() {
        transactor.callPrimary { session ->
            val dbOpen = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!
            dbOpen.countAsViolation = true
            session.update(dbOpen)
        }
    }

    private fun openWspCycle(): Token<BRAND_PRICING_ISSUE_CYCLE>? = service.openCycleForWspAudit(
        brandToken = brandToken,
        auditToken = AUDIT_TOKEN,
        windowStart = clock.currentDateTime().minusHours(AUDIT_AGE_HOURS),
    )

    private fun assertWspCycleNotOpened(
        openCycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        openProgram: PricingProgram,
    ) {
        val cyclesBefore = cycleSnapshots()

        assertThat(openWspCycle()).isNull()

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertNoCooldownRow()
        assertThat(takeLog(NOT_OPENED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "auditToken" to AUDIT_TOKEN.id,
                "reason" to "OPEN_CYCLE_EXISTS",
                "openCycleToken" to openCycleToken.id,
                "openProgram" to openProgram.name,
            ),
        )
    }

    private fun assertOpenedInCooldown(openedToken: Token<BRAND_PRICING_ISSUE_CYCLE>?, source: String) {
        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(WSP_ENFORCEMENT)
        }
        assertThat(takeLog(OPENED_IN_COOLDOWN_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "auditToken" to AUDIT_TOKEN.id,
                "cycleToken" to openedToken!!.id,
                "sources" to listOf(source),
            ),
        )
    }

    private fun assertNoCooldownRow() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)).isNull()
        }
    }

    private fun takeLog(message: String): Map<String, Any>? =
        TestInfoAppender.takeLastEntryContaining { it.message == message }?.metadata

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

    private fun expirationsForAllPrograms(expiresAt: DateTime): Map<PricingProgram, DateTime> =
        PricingProgram.entries.associateWith { expiresAt }

    private fun createMismatchedOpenCycle(mismatch: MismatchedOpenCycle) {
        createCycle(
            program = mismatch.program,
            windowStart = clock.currentDateTime(),
            sourceAuditToken = mismatch.sourceAuditToken,
            metadata = if (mismatch.hasStoredBlock) {
                BrandPricingIssueCycleMetadata(
                    cooldownBlockExpiresAt = clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS),
                )
            } else {
                BrandPricingIssueCycleMetadata()
            },
        )
    }

    private fun createCycle(
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        cooldownStartsAt: DateTime? = null,
        sourceAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null,
        metadata: BrandPricingIssueCycleMetadata = BrandPricingIssueCycleMetadata(),
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        return transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = program,
                windowStart = windowStart,
                computedAt = clock.currentDateTime(),
                sourceAuditToken = sourceAuditToken?.id,
                windowEnd = windowEnd,
                closeReason = closeReason,
                cooldownStartsAt = cooldownStartsAt,
                metadata = metadata,
            ).token
        }
    }

    private fun cycleSnapshots(): List<WspCycleSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = HISTORY_MAX_RESULTS,
            ).map { it.toSnapshot() }
        }
    }

    private fun openCycleSnapshot(): WspCycleSnapshot {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!.toSnapshot()
        }
    }

    private fun DbBrandPricingIssueCycle.toSnapshot(): WspCycleSnapshot = WspCycleSnapshot(
        token = token,
        program = program,
        windowStart = windowStart,
        windowEnd = windowEnd,
        closeReason = closeReason,
        cooldownStartsAt = cooldownStartsAt,
        actionDeadlineAt = actionDeadlineAt,
        countAsViolation = countAsViolation,
        sourceAuditToken = sourceAuditToken,
        firstIngestion = firstIngestion,
        lastIngestion = lastIngestion,
        firstCaptureAt = firstCaptureAt,
        lastCaptureAt = lastCaptureAt,
        computedAt = computedAt,
        updatedAt = updatedAt,
        metadata = metadata,
    )
}

internal enum class MismatchedOpenCycle(
    val program: PricingProgram,
    val sourceAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    val hasStoredBlock: Boolean,
) {
    WSP_CYCLE_FOR_ANOTHER_AUDIT(WSP_ENFORCEMENT, OTHER_AUDIT_TOKEN, hasStoredBlock = true),
    MSRP_CYCLE_WITH_THE_SAME_AUDIT_TOKEN(MSRP_ENFORCEMENT, AUDIT_TOKEN, hasStoredBlock = true),
    LEGACY_WSP_CYCLE_FOR_THE_AUDIT_WITHOUT_A_STORED_BLOCK(WSP_ENFORCEMENT, AUDIT_TOKEN, hasStoredBlock = false),
}

private data class WspCycleSnapshot(
    val token: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val cooldownStartsAt: DateTime?,
    val actionDeadlineAt: DateTime?,
    val countAsViolation: Boolean,
    val sourceAuditToken: String?,
    val firstIngestion: DateTime?,
    val lastIngestion: DateTime?,
    val firstCaptureAt: DateTime?,
    val lastCaptureAt: DateTime?,
    val computedAt: DateTime,
    val updatedAt: DateTime,
    val metadata: BrandPricingIssueCycleMetadata,
)
