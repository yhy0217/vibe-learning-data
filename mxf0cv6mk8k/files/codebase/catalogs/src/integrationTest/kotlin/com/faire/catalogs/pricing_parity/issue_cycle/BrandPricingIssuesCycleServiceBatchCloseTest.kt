package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.BatchCycleKeepReason
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.isEnforcement
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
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

private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"
private const val RESOLUTION_DEADLINE_DAYS = 8
private const val ENFORCEMENT_COOLDOWN_DAYS = 90
private const val REMEDIATION_COOLDOWN_DAYS = 30
private const val ENFORCEMENT_BLOCK_DAYS = 14
private const val REMEDIATION_MAX_CYCLE_DAYS = 30
private const val EXEMPTION_DAYS = 365
private const val CLOSED_LOG = "msrp_batch_cycle_closed"
private const val KEPT_LOG = "msrp_batch_cycle_close_kept"
private const val STUCK_LOG = "msrp_batch_cycle_stuck_in_review"
private const val SKIPPED_LOG = "msrp_batch_cycle_close_skipped"
private val ON = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON
private val SHADOW = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW
private val OFF = MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_OFF

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleServiceBatchCloseTest {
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
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
        TestInfoAppender.reset()
        TestWarningAppender.reset()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle closes an enforcement cycle fixed before its deadline and starts the cooldown there`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        val deadline = clock.currentDateTime().plusDays(RESOLUTION_DEADLINE_DAYS)
        stampActionDeadline(cycleToken, deadline)
        createIssue(status = RESOLVED, isEgregious = true, readyForActionsAt = clock.currentDateTime())

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            CloseFields(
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
                "program" to MSRP_ENFORCEMENT.name,
                "reason" to BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE.name,
                "cooldownStartsAt" to deadline.toString(),
                "countAsViolation" to false,
                "mode" to ON.name,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle in shadow logs the close and writes nothing`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        stampActionDeadline(cycleToken, clock.currentDateTime().plusDays(RESOLUTION_DEADLINE_DAYS))
        createIssue(status = RESOLVED, isEgregious = true, readyForActionsAt = clock.currentDateTime())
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
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle when off does nothing`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        createIssue(status = INVALID, isEgregious = true)
        val expirationsBefore = cooldownExpirations()

        service.closeBatchCycle(cycleToken, OFF)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
        assertThat(takeLog(CLOSED_LOG)).isNull()
        assertThat(takeLog(SKIPPED_LOG)).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle closes as no violations and ends the open-cycle block without a cooldown`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        createIssue(status = INVALID, isEgregious = true)
        val now = clock.currentDateTime()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            CloseFields(
                windowEnd = now,
                closeReason = BrandPricingIssueCycleCloseReason.NO_VIOLATIONS,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
        assertThat(cooldownExpirations()).isEqualTo(PricingProgram.entries.associateWith { now })
        assertThat(blockedPrograms()).isEmpty()
        assertThat(history().blockedPrograms(now)).isEmpty()
        val closedLog = takeLog(CLOSED_LOG)
        assertThat(closedLog).containsEntry(
            CustomLogDetails.key("reason"),
            BrandPricingIssueCycleCloseReason.NO_VIOLATIONS.name,
        )
        assertThat(closedLog).doesNotContainKey(CustomLogDetails.key("cooldownStartsAt"))
    }

    @Test
    fun `closeBatchCycle ignores rows captured after the last capture of the cycle`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        createIssue(status = INVALID, isEgregious = true)
        createIssue(status = PENDING, isEgregious = true, capturedAt = clock.currentDateTime())
        val now = clock.currentDateTime()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            CloseFields(
                windowEnd = now,
                closeReason = BrandPricingIssueCycleCloseReason.NO_VIOLATIONS,
                cooldownStartsAt = null,
                countAsViolation = false,
            ),
        )
    }

    @Test
    fun `closeBatchCycle never shortens an exemption`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        val cycleToken = openBatchCycle(isEgregious = true)
        createIssue(status = INVALID, isEgregious = true)
        val now = clock.currentDateTime()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(cooldownExpirations()).isEqualTo(
            PricingProgram.entries.associateWith { now } + (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
        assertThat(blockedPrograms()).containsExactly(WSP_ENFORCEMENT)
    }

    @Test
    fun `closeBatchCycle closes a remediation cycle with some rows fixed at 30 days with a 30-day cooldown`() {
        val cycleToken = openBatchCycle(isEgregious = false)
        val windowStart = clock.currentDateTime()
        createIssue(status = RESOLVED, isEgregious = false)
        createIssue(status = PENDING, isEgregious = false)
        clock.advance(REMEDIATION_MAX_CYCLE_DAYS + 1L, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        val cappedAt = windowStart.plusDays(REMEDIATION_MAX_CYCLE_DAYS)
        assertThat(closeFields(cycleToken)).isEqualTo(
            CloseFields(
                windowEnd = cappedAt,
                closeReason = BrandPricingIssueCycleCloseReason.PARTIAL_REMEDIATION,
                cooldownStartsAt = cappedAt,
                countAsViolation = false,
            ),
        )
        assertThat(cooldownExpirations())
            .isEqualTo(PricingProgram.entries.associateWith { cappedAt.plusDays(REMEDIATION_COOLDOWN_DAYS) })
        assertThat(history().cooldownExpirations(clock.currentDateTime())).isEqualTo(cooldownExpirations())
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle holds for an open appeal past the deadline and closes at the denial`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        stampActionDeadline(cycleToken, clock.currentDateTime().plusDays(1))
        createIssue(status = PENDING, isEgregious = true, readyForActionsAt = clock.currentDateTime())
        clock.advance(1, TimeUnit.HOURS)
        createAppeal()
        clock.advance(2, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        service.closeBatchCycle(cycleToken, SHADOW)
        assertThat(takeLog(KEPT_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to BatchCycleKeepReason.APPEAL_OPEN.name),
        )

        val decidedAt = clock.currentDateTime()
        denyAppeal(decidedAt)
        clock.advance(1, TimeUnit.HOURS)
        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(
            CloseFields(
                windowEnd = decidedAt,
                closeReason = BrandPricingIssueCycleCloseReason.APPEAL_DENIED,
                cooldownStartsAt = decidedAt,
                countAsViolation = false,
            ),
        )
        assertThat(history().cooldownExpirations(clock.currentDateTime())).isEqualTo(cooldownExpirations())
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle keeps an enforcement cycle with unresolved rows before the deadline`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        stampActionDeadline(cycleToken, clock.currentDateTime().plusDays(RESOLUTION_DEADLINE_DAYS))
        createIssue(status = PENDING, isEgregious = true, readyForActionsAt = clock.currentDateTime())
        val expirationsBefore = cooldownExpirations()

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
        assertThat(takeLog(KEPT_LOG)).isNull()

        service.closeBatchCycle(cycleToken, SHADOW)

        assertThat(takeLog(KEPT_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "cycleToken" to cycleToken.id,
                "program" to MSRP_ENFORCEMENT.name,
                "reason" to BatchCycleKeepReason.BEFORE_DEADLINE.name,
                "mode" to SHADOW.name,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle leaves a legacy WSP cycle without an open-cycle block alone`() {
        val now = clock.currentDateTime()
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = WSP_ENFORCEMENT,
                windowStart = now,
                computedAt = now,
                sourceAuditToken = Token.generate<PRICING_VIOLATION_AUDIT>().id,
            ).token
        }

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(takeLog(SKIPPED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to "NOT_BATCH_OPENED"),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle warns about an enforcement cycle still in review after the open-cycle block expires`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        val blockExpiresAt = clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)
        createIssue(status = REVIEW_REQUIRED, isEgregious = true)
        clock.advance(ENFORCEMENT_BLOCK_DAYS.toLong(), TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        val stuckLog = TestWarningAppender.takeLastEntryContaining { it.message == STUCK_LOG }?.metadata
        assertThat(stuckLog).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "cycleToken" to cycleToken.id,
                "program" to MSRP_ENFORCEMENT.name,
                "cooldownBlockExpiresAt" to blockExpiresAt.toString(),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle leaves a cycle that no MSRP batch opened alone`() {
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = clock.currentDateTime().minusDays(1),
                computedAt = clock.currentDateTime(),
                firstCaptureAt = clock.currentDateTime().minusDays(2),
            ).token
        }

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        assertThat(takeLog(SKIPPED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to "NOT_BATCH_OPENED"),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle warns about a batch-opened cycle missing its last capture time`() {
        val now = clock.currentDateTime()
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = now.minusDays(1),
                computedAt = now,
                firstCaptureAt = captureAt(),
                metadata = BrandPricingIssueCycleMetadata(
                    msrpViolationBatchRunsByDagId = mapOf(DAG_ID to batchRun(now)),
                    cooldownBlockExpiresAt = now.plusDays(ENFORCEMENT_BLOCK_DAYS),
                ),
            ).token
        }

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(OPEN_CLOSE_FIELDS)
        val skippedLog = TestWarningAppender.takeLastEntryContaining { it.message == SKIPPED_LOG }?.metadata
        assertThat(skippedLog).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to "MISSING_BATCH_FIELDS"),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `closeBatchCycle skips a cycle it already closed`() {
        val cycleToken = openBatchCycle(isEgregious = true)
        createIssue(status = INVALID, isEgregious = true)
        service.closeBatchCycle(cycleToken, ON)
        val closedFields = closeFields(cycleToken)
        val expirationsAfterClose = cooldownExpirations()
        clock.advance(1, TimeUnit.DAYS)

        service.closeBatchCycle(cycleToken, ON)

        assertThat(closeFields(cycleToken)).isEqualTo(closedFields)
        assertThat(cooldownExpirations()).isEqualTo(expirationsAfterClose)
        assertThat(takeLog(SKIPPED_LOG)).containsAllEntriesOf(
            CustomLogDetails.metadata("cycleToken" to cycleToken.id, "reason" to "NOT_OPEN"),
        )
    }

    private fun openBatchCycle(isEgregious: Boolean): Token<BRAND_PRICING_ISSUE_CYCLE> {
        val run = batchRun(clock.currentDateTime())
        return service.openCycleForBatch(brandToken, listOf(batchIssue(isEgregious)), DAG_ID, run)!!
    }

    private fun batchRun(runAt: DateTime): MsrpViolationBatchRun = MsrpViolationBatchRun(
        runId = "$DAG_ID/${runAt.millis}",
        runAt = runAt,
        ingestedAt = runAt,
        issueCount = 1,
        createdCount = 1,
    )

    private fun batchIssue(isEgregious: Boolean): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = brandToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productToken = Token.generate<PRODUCT>(),
        referenceMsrpCents = REFERENCE_MSRP_CENTS,
        currency = CURRENCY,
        pageOptionToken = null,
        canonicalCrawlToken = null,
        capturedAt = captureAt(),
        status = PENDING,
        rankingScore = null,
        isEgregious = isEgregious,
        sourceUrl = null,
        sellerRelationship = null,
        source = BRAND_WEBSITE,
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )

    private fun captureAt(): DateTime = clock.currentDateTime().minusDays(1)

    private fun createIssue(
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean,
        readyForActionsAt: DateTime? = null,
        capturedAt: DateTime = captureAt(),
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = REFERENCE_MSRP_CENTS, currency = CURRENCY),
                source = BRAND_WEBSITE,
                issueType = OVERPRICED,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = status,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }

    private fun stampActionDeadline(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>, deadline: DateTime) {
        transactor.callPrimary { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, cycleToken)
            dbCycle.actionDeadlineAt = deadline
            session.update(dbCycle)
        }
    }

    private fun createAppeal() {
        transactor.callPrimary { session ->
            appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>(),
            )
        }
    }

    private fun denyAppeal(decidedAt: DateTime) {
        transactor.callPrimary { session ->
            MsrpViolationAppealQueries.findByBrandToken(session, brandToken, maxResults = 1).single().setDecision(
                session = session,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = Token.generate<USER>(),
                adminComment = null,
                decidedAt = decidedAt,
            )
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

    private fun closeFields(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): CloseFields {
        return transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, cycleToken)
            CloseFields(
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

private val OPEN_CLOSE_FIELDS = CloseFields(
    windowEnd = null,
    closeReason = null,
    cooldownStartsAt = null,
    countAsViolation = false,
)

private data class CloseFields(
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val cooldownStartsAt: DateTime?,
    val countAsViolation: Boolean,
)
