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
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldowns
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshInputLoader
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueHistory
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.DbEntity
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val RESOLUTION_DEADLINE_DAYS = 8
private const val SET_DEADLINE_DAYS = 10
private const val HISTORY_MAX_RESULTS = 100
private const val MSRP_DAG_ID = "mq_mispricing_targeting_policy"
private const val AMAZON_DAG_ID = "mq_amazon_targeting_policy"
private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"
private const val ENFORCEMENT_BLOCK_DAYS = 14
private const val REMEDIATION_BLOCK_DAYS = 30
private const val EXEMPTION_DAYS = 365
private const val COOLDOWN_WRITE_FAILURE = "Injected failure after the open-cycle block write"
private val RECORDED_RUN_AT = DateTime.parse("2026-10-01T00:00:00Z")
private val OPENING_RUN = batchRun(MSRP_DAG_ID, RECORDED_RUN_AT.plusDays(1))
private val METADATA_WITH_RUNS_AND_AUDIT = BrandPricingIssueCycleMetadata(
    lastScannedAt = DateTime.parse("2026-09-30T00:00:00Z"),
    audit = mapOf("batchSeq" to "2", "closeReason" to "completed all expired"),
    msrpViolationBatchRunsByDagId = mapOf(
        MSRP_DAG_ID to batchRun(MSRP_DAG_ID, RECORDED_RUN_AT),
        AMAZON_DAG_ID to batchRun(AMAZON_DAG_ID, RECORDED_RUN_AT.minusDays(1)),
    ),
)

private fun batchRun(dagId: String, runAt: DateTime): MsrpViolationBatchRun = MsrpViolationBatchRun(
    runId = "$dagId/${runAt.toString("yyyyMMdd'T'HHmmss")}",
    runAt = runAt,
    ingestedAt = runAt.plusHours(1),
    issueCount = 3,
    createdCount = 2,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleServiceTest {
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
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var refreshInputLoader: BrandPricingIssueCycleRefreshInputLoader

    @Inject
    private lateinit var jobPublisher: JobPublisher

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
        TestInfoAppender.reset()
    }

    @Test
    fun `refreshCycle opens MSRP enforcement for an egregious pending mispricing issue`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        publishProducts(count = 2)
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

        service.refreshCycle(brandToken)

        val history = history()
        with(history.current!!) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(windowStart).isEqualTo(readyForActionsAt)
            assertThat(windowEnd).isNull()
            assertThat(countAsViolation).isTrue()
            assertThat(isOpen()).isTrue()
        }
        assertThat(openCycleSnapshot().lastScannedAt).isEqualTo(clock.currentDateTime())
        assertThat(history.past).isEmpty()
    }

    @Test
    fun `refreshCycle is idempotent for an open cycle and updates computedAt`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

        service.refreshCycle(brandToken)
        val first = openCycleSnapshot()
        val firstToken = first.token
        val firstComputedAt = first.computedAt
        val firstLastScannedAt = first.lastScannedAt!!

        clock.advance(1, TimeUnit.MINUTES)
        service.refreshCycle(brandToken)

        val second = openCycleSnapshot()
        with(second) {
            assertThat(token).isEqualTo(firstToken)
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(windowEnd).isNull()
            assertThat(computedAt).isGreaterThan(firstComputedAt)
            assertThat(lastScannedAt).isGreaterThan(firstLastScannedAt)
        }
        assertThat(cycleSnapshots()).hasSize(1)
    }

    @Test
    fun `refreshCycle closes remediates before the deadline and does not rewrite the closed row`() {
        val windowStart = clock.currentDateTime().minusDays(5)
        publishProducts(count = 2)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            firstCaptureAt = windowStart.minusDays(1),
        )
        createMsrpMispricingIssue(
            capturedAt = windowStart.minusDays(1),
            status = RESOLVED,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )

        service.refreshCycle(brandToken)

        val expectedDeadline = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS)
        val closed = cycleSnapshots().single()
        with(closed) {
            assertThat(windowEnd).isEqualTo(expectedDeadline)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE)
            assertThat(cooldownStartsAt).isEqualTo(expectedDeadline)
            assertThat(countAsViolation).isTrue()
            assertThat(lastScannedAt).isEqualTo(clock.currentDateTime())
        }
        val closedToken = closed.token
        val closedComputedAt = closed.computedAt
        val closedUpdatedAt = closed.updatedAt
        val closedLastScannedAt = closed.lastScannedAt
        assertThat(history().current).isNull()

        clock.advance(1, TimeUnit.MINUTES)
        service.refreshCycle(brandToken)

        val afterSecondRefresh = cycleSnapshots().single()
        with(afterSecondRefresh) {
            assertThat(token).isEqualTo(closedToken)
            assertThat(windowEnd).isEqualTo(expectedDeadline)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE)
            assertThat(cooldownStartsAt).isEqualTo(expectedDeadline)
            assertThat(computedAt).isEqualTo(closedComputedAt)
            assertThat(updatedAt).isEqualTo(closedUpdatedAt)
            assertThat(lastScannedAt).isEqualTo(closedLastScannedAt)
        }
        assertThat(history().current).isNull()
    }

    @Test
    fun `refreshCycle skips issues captured before lastScannedAt after a closed cycle`() {
        val windowEnd = clock.currentDateTime().minusDays(10)
        val lastScannedAt = clock.currentDateTime().minusDays(2)
        publishProducts(count = 2)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = windowEnd.minusDays(14),
            windowEnd = windowEnd,
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            firstCaptureAt = windowEnd.minusDays(14),
            lastScannedAt = lastScannedAt,
        )
        createMsrpMispricingIssue(
            capturedAt = lastScannedAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = lastScannedAt.minusHours(1),
        )

        service.refreshCycle(brandToken)

        assertThat(history().current).isNull()
        assertThat(cycleSnapshots().single().lastScannedAt).isEqualTo(lastScannedAt)

        createMsrpMispricingIssue(
            capturedAt = lastScannedAt.plusMinutes(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = lastScannedAt.plusMinutes(1),
        )

        service.refreshCycle(brandToken)

        with(history().current!!) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(isOpen()).isTrue()
        }
        assertThat(openCycleSnapshot().lastScannedAt).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `refreshCycle stamps first outreach plus the resolution deadline when it opens an MSRP enforcement cycle`() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, SET_DEADLINE_DAYS.toLong())
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

        service.refreshCycle(brandToken)

        with(openCycleSnapshot()) {
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(actionDeadlineAt).isEqualTo(readyForActionsAt.plusDays(SET_DEADLINE_DAYS))
        }
    }

    @Test
    fun `refreshCycle stamps the action deadline when it opens an Amazon enforcement cycle`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            source = AMAZON,
        )

        service.refreshCycle(brandToken)

        with(openCycleSnapshot()) {
            assertThat(program).isEqualTo(PricingProgram.AMAZON_ENFORCEMENT)
            assertThat(actionDeadlineAt).isEqualTo(readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS))
        }
    }

    @Test
    fun `refreshCycle leaves the action deadline empty when it opens a remediation cycle`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = false,
            readyForActionsAt = readyForActionsAt,
        )

        service.refreshCycle(brandToken)

        with(openCycleSnapshot()) {
            assertThat(program).isEqualTo(PricingProgram.OVERPRICE_REMEDIATION)
            assertThat(actionDeadlineAt).isNull()
        }
    }

    @Test
    fun `refreshCycle keeps a stored action deadline when it updates the open cycle`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(1)
        val extendedDeadline = readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS + 14)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = readyForActionsAt,
            actionDeadlineAt = extendedDeadline,
        )
        createMsrpMispricingIssue(
            capturedAt = readyForActionsAt.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )

        service.refreshCycle(brandToken)

        with(openCycleSnapshot()) {
            assertThat(lastScannedAt).isEqualTo(clock.currentDateTime())
            assertThat(actionDeadlineAt).isEqualTo(extendedDeadline)
        }
    }

    @Test
    fun `refreshCycle keeps a stored action deadline when it closes the cycle`() {
        val windowStart = clock.currentDateTime().minusDays(5)
        val extendedDeadline = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS + 14)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = extendedDeadline,
            firstCaptureAt = windowStart.minusDays(1),
        )
        createMsrpMispricingIssue(
            capturedAt = windowStart.minusDays(1),
            status = RESOLVED,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )

        service.refreshCycle(brandToken)

        with(cycleSnapshots().single()) {
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE)
            assertThat(actionDeadlineAt).isEqualTo(extendedDeadline)
        }
    }

    @Test
    fun `refreshCycle keeps an enforcement cycle open past the derived deadline until its extended deadline`() {
        val windowStart = clock.currentDateTime().minusDays(RESOLUTION_DEADLINE_DAYS + 2)
        createExtendedEnforcementCycleWithPendingIssue(windowStart, extendedDeadline = clock.currentDateTime().plusDays(4))

        service.refreshCycle(brandToken)

        assertThat(openCycleSnapshot().windowEnd).isNull()
    }

    @Test
    fun `refreshCycle closes an extended enforcement cycle on the derived deadline when stored deadline reads are off`() {
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013, false)
        val windowStart = clock.currentDateTime().minusDays(RESOLUTION_DEADLINE_DAYS + 2)
        createExtendedEnforcementCycleWithPendingIssue(windowStart, extendedDeadline = clock.currentDateTime().plusDays(4))

        service.refreshCycle(brandToken)

        val derivedDeadline = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS)
        with(cycleSnapshots().single()) {
            assertThat(windowEnd).isEqualTo(derivedDeadline)
            assertThat(closeReason).isEqualTo(BrandPricingIssueCycleCloseReason.PARTIAL_DOWNRANK)
        }
    }

    @Test
    fun `getOpenCycle returns the open cycle with its stored action deadline`() {
        val storedDeadline = clock.currentDateTime().plusDays(3)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(30),
            windowEnd = clock.currentDateTime().minusDays(16),
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )
        val openCycleToken = createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
            actionDeadlineAt = storedDeadline,
        )

        with(openCycle()!!) {
            assertThat(token).isEqualTo(openCycleToken)
            assertThat(actionDeadlineAt).isEqualTo(storedDeadline)
        }
    }

    @Test
    fun `getOpenCyclesByBrandTokens returns the open cycle of each requested brand that has one`() {
        val otherBrandToken = serviceEventFixture.createBrand().token
        val closedOnlyBrandToken = serviceEventFixture.createBrand().token
        val openCycleToken = createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )
        val otherOpenCycleToken = createCycle(
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(2),
            cycleBrandToken = otherBrandToken,
        )
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(30),
            windowEnd = clock.currentDateTime().minusDays(16),
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
            cycleBrandToken = closedOnlyBrandToken,
        )

        val openCycles = transactor.callPrimaryReadOnly { session ->
            service.getOpenCyclesByBrandTokens(session, setOf(brandToken, otherBrandToken, closedOnlyBrandToken))
        }

        assertThat(openCycles.mapValues { (_, cycle) -> cycle.token }).containsOnly(
            entry(brandToken, openCycleToken),
            entry(otherBrandToken, otherOpenCycleToken),
        )
    }

    @Test
    fun `getOpenCycle returns null when there is no open cycle`() {
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(14),
            windowEnd = clock.currentDateTime().minusDays(1),
            closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
        )

        assertThat(openCycle()).isNull()
    }

    @Test
    fun `refreshCycle keeps batch runs and the audit map when it updates the open cycle`() {
        val windowStart = clock.currentDateTime().minusDays(1)
        createCycle(program = MSRP_ENFORCEMENT, windowStart = windowStart, metadata = METADATA_WITH_RUNS_AND_AUDIT)
        createMsrpMispricingIssue(
            capturedAt = windowStart.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )
        clock.advance(1, TimeUnit.MINUTES)

        service.refreshCycle(brandToken)

        assertThat(openCycleMetadata())
            .isEqualTo(METADATA_WITH_RUNS_AND_AUDIT.copy(lastScannedAt = clock.currentDateTime()))
    }

    @Test
    fun `refreshCycle keeps batch runs and the audit map when it closes the open cycle`() {
        val windowStart = clock.currentDateTime().minusDays(5)
        publishProducts(count = 2)
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            firstCaptureAt = windowStart.minusDays(1),
            metadata = METADATA_WITH_RUNS_AND_AUDIT,
        )
        createMsrpMispricingIssue(
            capturedAt = windowStart.minusDays(1),
            status = RESOLVED,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )

        service.refreshCycle(brandToken)

        assertThat(history().current).isNull()
        assertThat(cycleMetadata().single())
            .isEqualTo(METADATA_WITH_RUNS_AND_AUDIT.copy(lastScannedAt = clock.currentDateTime()))
    }

    @Test
    fun `refreshCycle keeps batch runs and the audit map when it only stamps lastScannedAt`() {
        createCycle(
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
            metadata = METADATA_WITH_RUNS_AND_AUDIT,
        )

        service.refreshCycle(brandToken)

        assertThat(openCycleMetadata())
            .isEqualTo(METADATA_WITH_RUNS_AND_AUDIT.copy(lastScannedAt = clock.currentDateTime()))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens MSRP enforcement for a mixed overpriced batch spanning its capture window`() {
        val now = clock.currentDateTime()
        val earliestCapture = now.minusDays(3)
        val latestCapture = now.minusDays(1)

        val openedToken = openCycleForBatch(
            listOf(
                batchIssue(isEgregious = false, capturedAt = latestCapture),
                batchIssue(isEgregious = true, capturedAt = earliestCapture),
                batchIssue(isEgregious = null, capturedAt = now.minusDays(2)),
            ),
        )

        with(cycleSnapshots().single()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
            assertThat(windowStart).isEqualTo(now)
            assertThat(firstIngestion).isEqualTo(now)
            assertThat(lastIngestion).isEqualTo(now)
            assertThat(computedAt).isEqualTo(now)
            assertThat(firstCaptureAt).isEqualTo(earliestCapture)
            assertThat(lastCaptureAt).isEqualTo(latestCapture)
            assertThat(countAsViolation).isFalse()
            assertThat(sourceAuditToken).isNull()
            assertThat(actionDeadlineAt).isNull()
            assertThat(windowEnd).isNull()
            assertThat(closeReason).isNull()
            assertThat(cooldownStartsAt).isNull()
        }
        assertThat(TestInfoAppender.takeLastEntryContaining { it.message == "msrp_batch_cycle_opened" }!!.metadata)
            .containsAllEntriesOf(
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "cycleToken" to openedToken!!.id,
                    "program" to MSRP_ENFORCEMENT.name,
                ),
            )
    }

    @Test
    fun `openCycleForBatch opens Amazon enforcement for an egregious Amazon batch`() {
        val openedToken = openCycleForBatch(listOf(batchIssue(source = AMAZON, isEgregious = true)))

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(PricingProgram.AMAZON_ENFORCEMENT)
        }
    }

    @Test
    fun `openCycleForBatch opens a cycle for created issues still waiting for review`() {
        val openedToken = openCycleForBatch(
            listOf(batchIssue(isEgregious = true, status = REVIEW_REQUIRED)),
        )

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens nothing when the batch created no issues`() {
        assertThat(openCycleForBatch(listOf())).isNull()

        assertThat(cycleSnapshots()).isEmpty()
        assertThat(takeCycleNotOpenedLog())
            .containsAllEntriesOf(CustomLogDetails.metadata("brandToken" to brandToken.id, "reason" to "NO_CREATED_ISSUES"))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens nothing when no created issue fits a program`() {
        val createdIssues = listOf(batchIssue(issueType = UNDERPRICED, isEgregious = true))

        assertThat(openCycleForBatch(createdIssues)).isNull()

        assertThat(cycleSnapshots()).isEmpty()
        assertThat(takeCycleNotOpenedLog())
            .containsAllEntriesOf(CustomLogDetails.metadata("brandToken" to brandToken.id, "reason" to "NO_PROGRAM"))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens nothing when a cycle of the same program is open`() {
        val openCycleToken = createCycle(program = MSRP_ENFORCEMENT, windowStart = clock.currentDateTime().minusDays(1))
        val cyclesBefore = cycleSnapshots()

        assertThat(openCycleForBatch(listOf(batchIssue(isEgregious = true)))).isNull()

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "OPEN_CYCLE_EXISTS",
                "program" to MSRP_ENFORCEMENT.name,
                "openCycleToken" to openCycleToken.id,
                "openProgram" to MSRP_ENFORCEMENT.name,
            ),
        )
    }

    @Test
    fun `a later batch does not extend an open batch cycle's capture range`() {
        val firstCapture = clock.currentDateTime().minusDays(2)
        openCycleForBatch(listOf(batchIssue(isEgregious = true, capturedAt = firstCapture)))!!

        assertThat(openCycleForBatch(listOf(batchIssue(isEgregious = true, capturedAt = clock.currentDateTime()))))
            .isNull()

        with(openCycleSnapshot()) {
            assertThat(firstCaptureAt).isEqualTo(firstCapture)
            assertThat(lastCaptureAt).isEqualTo(firstCapture)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens nothing when a cycle of another program is open`() {
        val openCycleToken = createCycle(
            program = PricingProgram.WSP_ENFORCEMENT,
            windowStart = clock.currentDateTime().minusDays(1),
        )
        val cyclesBefore = cycleSnapshots()

        assertThat(openCycleForBatch(listOf(batchIssue(isEgregious = true)))).isNull()

        assertThat(cycleSnapshots()).isEqualTo(cyclesBefore)
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "OPEN_CYCLE_EXISTS",
                "program" to MSRP_ENFORCEMENT.name,
                "openCycleToken" to openCycleToken.id,
                "openProgram" to PricingProgram.WSP_ENFORCEMENT.name,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch waits out the 90-day cooldown between enforcement cycles`() {
        val cooldownStartsAt = clock.currentDateTime().minusDays(90).plusMinutes(1)
        createClosedCycle(program = MSRP_ENFORCEMENT, cooldownStartsAt = cooldownStartsAt)
        val createdIssues = listOf(batchIssue(isEgregious = true))

        assertThat(openCycleForBatch(createdIssues)).isNull()
        assertThat(history().current).isNull()
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "IN_COOLDOWN",
                "program" to MSRP_ENFORCEMENT.name,
                "cooldownExpiresAtByProgram" to mapOf(
                    MSRP_ENFORCEMENT.name to cooldownStartsAt.plusDays(90).toString(),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)
        val openedToken = openCycleForBatch(createdIssues)

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch waits out the 30-day cooldown before a remediation cycle`() {
        val cooldownStartsAt = clock.currentDateTime().minusDays(30).plusMinutes(1)
        createClosedCycle(program = PricingProgram.OVERPRICE_REMEDIATION, cooldownStartsAt = cooldownStartsAt)
        val createdIssues = listOf(batchIssue(issueType = UNDERPRICED, isEgregious = false))

        assertThat(openCycleForBatch(createdIssues)).isNull()
        assertThat(history().current).isNull()
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "IN_COOLDOWN",
                "program" to PricingProgram.UNDERPRICE_REMEDIATION.name,
                "cooldownExpiresAtByProgram" to mapOf(
                    PricingProgram.UNDERPRICE_REMEDIATION.name to cooldownStartsAt.plusDays(30).toString(),
                ),
            ),
        )

        clock.advance(1, TimeUnit.MINUTES)
        val openedToken = openCycleForBatch(createdIssues)

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(PricingProgram.UNDERPRICE_REMEDIATION)
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch falls back to the highest-priority program out of cooldown`() {
        val cooldownStartsAt = clock.currentDateTime().minusDays(10)
        createClosedCycle(program = MSRP_ENFORCEMENT, cooldownStartsAt = cooldownStartsAt)
        val createdIssues = listOf(batchIssue(isEgregious = true), batchIssue(isEgregious = false))

        assertThat(openCycleForBatch(createdIssues)).isNull()
        assertThat(history().current).isNull()
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "IN_COOLDOWN",
                "program" to MSRP_ENFORCEMENT.name,
                "cooldownExpiresAtByProgram" to mapOf(
                    MSRP_ENFORCEMENT.name to cooldownStartsAt.plusDays(90).toString(),
                    PricingProgram.OVERPRICE_REMEDIATION.name to cooldownStartsAt.plusDays(30).toString(),
                ),
            ),
        )

        clock.advance(20, TimeUnit.DAYS)
        val openedToken = openCycleForBatch(createdIssues)

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(PricingProgram.OVERPRICE_REMEDIATION)
        }
        assertThat(TestInfoAppender.takeLastEntryContaining { it.message == "msrp_batch_cycle_opened" }!!.metadata)
            .containsAllEntriesOf(
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "cycleToken" to openedToken!!.id,
                    "program" to PricingProgram.OVERPRICE_REMEDIATION.name,
                ),
            )
    }

    @Test
    fun `openCycleForBatch blocks every program for 14 days when it opens an enforcement cycle`() {
        openCycleForBatch(listOf(batchIssue(isEgregious = true)))

        assertThat(openCycleSnapshot().program).isEqualTo(MSRP_ENFORCEMENT)
        assertThat(cooldownExpirations())
            .isEqualTo(expirationsForAllPrograms(clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)))
    }

    @Test
    fun `openCycleForBatch blocks every program for 30 days when it opens a remediation cycle`() {
        openCycleForBatch(listOf(batchIssue(isEgregious = false)))

        assertThat(openCycleSnapshot().program).isEqualTo(PricingProgram.OVERPRICE_REMEDIATION)
        assertThat(cooldownExpirations())
            .isEqualTo(expirationsForAllPrograms(clock.currentDateTime().plusDays(REMEDIATION_BLOCK_DAYS)))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch stores the block expiry and the batch run on the cycle metadata and logs the expiry`() {
        val expectedExpiresAt = clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)

        val openedToken = openCycleForBatch(listOf(batchIssue(isEgregious = true)))

        assertThat(openCycleMetadata()).isEqualTo(
            BrandPricingIssueCycleMetadata(
                cooldownBlockExpiresAt = expectedExpiresAt,
                msrpViolationBatchRunsByDagId = mapOf(MSRP_DAG_ID to OPENING_RUN),
            ),
        )
        assertThat(TestInfoAppender.takeLastEntryContaining { it.message == "msrp_batch_cycle_opened" }!!.metadata)
            .containsAllEntriesOf(
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "cycleToken" to openedToken!!.id,
                    "program" to MSRP_ENFORCEMENT.name,
                    "cooldownBlockExpiresAt" to expectedExpiresAt.toString(),
                ),
            )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `openCycleForBatch opens nothing when the chosen program has an unexpired exemption`() {
        assertThat(cooldownService.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())
        val exemption = mapOf(MSRP_ENFORCEMENT to clock.currentDateTime().plusDays(EXEMPTION_DAYS))
        seedCooldown(exemption)

        assertThat(openCycleForBatch(listOf(batchIssue(isEgregious = true)))).isNull()

        assertThat(cycleSnapshots()).isEmpty()
        assertThat(cooldownExpirations()).isEqualTo(exemption)
        assertThat(takeCycleNotOpenedLog()).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "reason" to "PROGRAM_BLOCKED",
                "program" to MSRP_ENFORCEMENT.name,
                "blockedPrograms" to listOf(MSRP_ENFORCEMENT.name),
            ),
        )
    }

    @Test
    fun `openCycleForBatch opens a cycle when only another program has an exemption`() {
        seedCooldown(mapOf(PricingProgram.AMAZON_ENFORCEMENT to clock.currentDateTime().plusDays(3)))

        val openedToken = openCycleForBatch(listOf(batchIssue(isEgregious = true)))

        with(openCycleSnapshot()) {
            assertThat(token).isEqualTo(openedToken)
            assertThat(program).isEqualTo(MSRP_ENFORCEMENT)
        }
        assertThat(cooldownExpirations())
            .isEqualTo(expirationsForAllPrograms(clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)))
    }

    @Test
    fun `openCycleForBatch keeps an exemption that outlasts the block`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(PricingProgram.WSP_ENFORCEMENT to exemptionExpiresAt))

        openCycleForBatch(listOf(batchIssue(isEgregious = true)))

        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(
                expiresAt = clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS),
                overrides = mapOf(PricingProgram.WSP_ENFORCEMENT to exemptionExpiresAt),
            ),
        )
    }

    @Test
    fun `openCycleForBatch falls back to the next program when the first one is blocked`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(MSRP_ENFORCEMENT to exemptionExpiresAt))

        openCycleForBatch(listOf(batchIssue(isEgregious = true), batchIssue(isEgregious = false)))

        assertThat(openCycleSnapshot().program).isEqualTo(PricingProgram.OVERPRICE_REMEDIATION)
        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(
                expiresAt = clock.currentDateTime().plusDays(REMEDIATION_BLOCK_DAYS),
                overrides = mapOf(MSRP_ENFORCEMENT to exemptionExpiresAt),
            ),
        )
    }

    @Test
    fun `openCycleForBatch writes neither the cycle nor the block when the transaction fails after both writes`() {
        val failingService = BrandPricingIssuesCycleService(
            transactor = CooldownWriteFailingTransactor(transactor),
            clock = clock,
            settings = settings,
            refreshInputLoader = refreshInputLoader,
            cycleFactory = cycleFactory,
            cooldownService = cooldownService,
            jobPublisher = jobPublisher,
        )

        assertThatThrownBy {
            failingService.openCycleForBatch(brandToken, listOf(batchIssue(isEgregious = true)), MSRP_DAG_ID, OPENING_RUN)
        }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage(COOLDOWN_WRITE_FAILURE)

        assertThat(cycleSnapshots()).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)).isNull()
        }
    }

    private fun openCycleForBatch(createdIssues: List<MsrpMispricingIssue>): Token<BRAND_PRICING_ISSUE_CYCLE>? {
        return service.openCycleForBatch(brandToken, createdIssues, MSRP_DAG_ID, OPENING_RUN)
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

    private fun expirationsForAllPrograms(
        expiresAt: DateTime,
        overrides: Map<PricingProgram, DateTime> = mapOf(),
    ): Map<PricingProgram, DateTime> {
        return PricingProgram.entries.associateWith { expiresAt } + overrides
    }

    private fun takeCycleNotOpenedLog(): Map<String, Any> =
        TestInfoAppender.takeLastEntryContaining { it.message == "msrp_batch_cycle_not_opened" }!!.metadata

    private fun createClosedCycle(program: PricingProgram, cooldownStartsAt: DateTime) {
        createCycle(
            program = program,
            windowStart = cooldownStartsAt.minusDays(14),
            windowEnd = cooldownStartsAt,
            closeReason = BrandPricingIssueCycleCloseReason.ALL_REMEDIATED_BEFORE_DEADLINE,
            cooldownStartsAt = cooldownStartsAt,
        )
    }

    private fun batchIssue(
        isEgregious: Boolean?,
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        status: ProductUniverseProductOptionPriceStatus = PENDING,
        capturedAt: DateTime = clock.currentDateTime().minusDays(1),
    ): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = brandToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productToken = Token.generate<PRODUCT>(),
        referenceMsrpCents = REFERENCE_MSRP_CENTS,
        currency = CURRENCY,
        pageOptionToken = null,
        canonicalCrawlToken = null,
        capturedAt = capturedAt,
        status = status,
        rankingScore = null,
        isEgregious = isEgregious,
        sourceUrl = null,
        sellerRelationship = null,
        source = source,
        issueType = issueType,
        sourceProductOptionName = null,
    )

    private fun openCycleMetadata(): BrandPricingIssueCycleMetadata {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!.metadata
        }
    }

    private fun cycleMetadata(): List<BrandPricingIssueCycleMetadata> {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = HISTORY_MAX_RESULTS,
            ).map { it.metadata }
        }
    }

    private fun history(): BrandPricingIssueHistory {
        return transactor.callPrimaryReadOnly { session ->
            service.getHistory(session, brandToken)
        }
    }

    private fun openCycle(): BrandPricingIssueCycle? {
        return transactor.callPrimaryReadOnly { session ->
            service.getOpenCycle(session, brandToken)
        }
    }

    private fun cycleSnapshots(): List<CycleSnapshot> {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = HISTORY_MAX_RESULTS,
            ).map { dbCycle -> cycleSnapshot(session, dbCycle) }
        }
    }

    private fun openCycleSnapshot(): CycleSnapshot {
        return transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findOpenByBrandToken(session, brandToken)!!
            cycleSnapshot(session, dbCycle)
        }
    }

    private fun cycleSnapshot(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
    ): CycleSnapshot {
        return CycleSnapshot(
            token = dbCycle.token,
            program = dbCycle.program,
            windowStart = dbCycle.windowStart,
            windowEnd = dbCycle.windowEnd,
            closeReason = dbCycle.closeReason,
            cooldownStartsAt = dbCycle.cooldownStartsAt,
            actionDeadlineAt = dbCycle.actionDeadlineAt,
            countAsViolation = dbCycle.countAsViolation,
            sourceAuditToken = dbCycle.sourceAuditToken,
            firstIngestion = dbCycle.firstIngestion,
            lastIngestion = dbCycle.lastIngestion,
            firstCaptureAt = dbCycle.firstCaptureAt,
            lastCaptureAt = dbCycle.lastCaptureAt,
            computedAt = dbCycle.computedAt,
            updatedAt = dbCycle.updatedAt,
            lastScannedAt = dbCycle.metadata.lastScannedAt,
        )
    }

    private fun createCycle(
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        cooldownStartsAt: DateTime? = null,
        actionDeadlineAt: DateTime? = null,
        countAsViolation: Boolean = false,
        firstCaptureAt: DateTime? = null,
        lastScannedAt: DateTime? = null,
        metadata: BrandPricingIssueCycleMetadata = BrandPricingIssueCycleMetadata(lastScannedAt = lastScannedAt),
        cycleBrandToken: Token<BRAND> = brandToken,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        return transactor.callPrimary { session ->
            val dbCycle = cycleFactory.create(
                session = session,
                brandToken = cycleBrandToken,
                program = program,
                windowStart = windowStart,
                computedAt = clock.currentDateTime(),
                firstCaptureAt = firstCaptureAt,
            )
            dbCycle.windowEnd = windowEnd
            dbCycle.closeReason = closeReason
            dbCycle.cooldownStartsAt = cooldownStartsAt
            dbCycle.actionDeadlineAt = actionDeadlineAt
            dbCycle.countAsViolation = countAsViolation
            dbCycle.metadata = metadata
            session.update(dbCycle)
            dbCycle.token
        }
    }

    private fun createExtendedEnforcementCycleWithPendingIssue(windowStart: DateTime, extendedDeadline: DateTime) {
        createCycle(
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = extendedDeadline,
            firstCaptureAt = windowStart.minusDays(1),
        )
        createMsrpMispricingIssue(
            capturedAt = windowStart.minusDays(1),
            status = PENDING,
            isEgregious = true,
            readyForActionsAt = windowStart,
        )
    }

    private fun publishProducts(count: Int) {
        repeat(count) { productBuilderProvider.get().build(brandToken) }
    }

    private fun createMsrpMispricingIssue(
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean,
        readyForActionsAt: DateTime?,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = source,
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
}

private class CooldownWriteFailingTransactor(private val delegate: Transactor) : Transactor by delegate {
    override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T {
        return delegate.callPrimary(retryStrategy) { session -> block(CooldownWriteFailingSession(session)) }
    }
}

private class CooldownWriteFailingSession(private val delegate: WriteSession) : WriteSession by delegate {
    override fun <T : DbEntity> update(entity: T): T {
        delegate.update(entity)
        if (entity is DbBrandPricingIssueCooldown) {
            delegate.flush()
            error(COOLDOWN_WRITE_FAILURE)
        }
        return entity
    }
}

private data class CycleSnapshot(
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
    val lastScannedAt: DateTime?,
)
