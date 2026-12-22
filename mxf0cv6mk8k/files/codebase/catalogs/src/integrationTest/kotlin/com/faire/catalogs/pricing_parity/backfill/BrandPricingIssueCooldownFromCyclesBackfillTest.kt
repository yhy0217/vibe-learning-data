package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.CLOSED_CYCLE
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.OPEN_CYCLE
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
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
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime.parse("2026-11-24T12:00:00.000Z")
private val ENFORCEMENT_PROGRAMS = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)
private val REMEDIATION_PROGRAMS = setOf(OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownFromCyclesBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        brandToken = Token.generate()
    }

    @Test
    fun `restores the cooldowns of a closed enforcement cycle`() {
        val cooldownStartsAt = NOW.minusDays(10)
        createClosedCycle(brandToken, WSP_ENFORCEMENT, cooldownStartsAt)

        runBackfill()

        assertThat(findCooldownExpirations(brandToken)).isEqualTo(
            ENFORCEMENT_PROGRAMS.associateWith { cooldownStartsAt.plusDays(90) } +
                REMEDIATION_PROGRAMS.associateWith { cooldownStartsAt.plusDays(30) },
        )
        assertThat(findCooldownTypes(brandToken)).isEqualTo(PricingProgram.entries.associateWith { CLOSED_CYCLE })
    }

    @Test
    fun `leaves out programs whose cooldown already ended`() {
        val cooldownStartsAt = NOW.minusDays(60)
        createClosedCycle(brandToken, WSP_ENFORCEMENT, cooldownStartsAt)

        runBackfill()

        assertThat(findCooldownExpirations(brandToken))
            .isEqualTo(ENFORCEMENT_PROGRAMS.associateWith { cooldownStartsAt.plusDays(90) })
    }

    @Test
    fun `keeps the latest expiry per program across several closes`() {
        val enforcementStartsAt = NOW.minusDays(20)
        val remediationStartsAt = NOW.minusDays(5)
        createClosedCycle(brandToken, WSP_ENFORCEMENT, enforcementStartsAt)
        createClosedCycle(brandToken, OVERPRICE_REMEDIATION, remediationStartsAt)

        runBackfill()

        assertThat(findCooldownExpirations(brandToken)).isEqualTo(
            ENFORCEMENT_PROGRAMS.associateWith { enforcementStartsAt.plusDays(90) } +
                REMEDIATION_PROGRAMS.associateWith { remediationStartsAt.plusDays(30) },
        )
    }

    @Test
    fun `never shortens a later existing expiration`() {
        val exemptionExpiresAt = NOW.plusYears(1)
        seedCooldown(brandToken, mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        val cooldownStartsAt = NOW.minusDays(10)
        createClosedCycle(brandToken, MSRP_ENFORCEMENT, cooldownStartsAt)

        runBackfill()

        assertThat(findCooldownExpirations(brandToken)).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to exemptionExpiresAt,
                MSRP_ENFORCEMENT to cooldownStartsAt.plusDays(90),
                AMAZON_ENFORCEMENT to cooldownStartsAt.plusDays(90),
            ) + REMEDIATION_PROGRAMS.associateWith { cooldownStartsAt.plusDays(30) },
        )
        assertThat(findCooldownTypes(brandToken))
            .isEqualTo((PricingProgram.entries - WSP_ENFORCEMENT).associateWith { CLOSED_CYCLE })
    }

    @Test
    fun `restores an open cycle's block on every program`() {
        val blockExpiresAt = NOW.plusDays(14)
        cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = NOW.minusDays(1),
            cooldownBlockExpiresAt = blockExpiresAt,
        )

        runBackfill()

        assertThat(findCooldownExpirations(brandToken)).isEqualTo(PricingProgram.entries.associateWith { blockExpiresAt })
        assertThat(findCooldownTypes(brandToken)).isEqualTo(PricingProgram.entries.associateWith { OPEN_CYCLE })
    }

    @Test
    fun `includeOpenCycleBlocks false skips open cycles`() {
        cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = NOW.minusDays(1),
            cooldownBlockExpiresAt = NOW.plusDays(14),
        )

        runBackfill(params = BrandPricingIssueCooldownFromCyclesBackfill.Params(includeOpenCycleBlocks = false))

        assertThat(findCooldownExpirations(brandToken)).isNull()
    }

    @Test
    fun `cooldown start bounds restrict which closed cycles are replayed`() {
        val earlyBrandToken = Token.generate<BRAND>()
        val lateBrandToken = Token.generate<BRAND>()
        createClosedCycle(earlyBrandToken, WSP_ENFORCEMENT, NOW.minusDays(20))
        createClosedCycle(brandToken, WSP_ENFORCEMENT, NOW.minusDays(10))
        createClosedCycle(lateBrandToken, WSP_ENFORCEMENT, NOW.minusDays(2))

        runBackfill(
            params = BrandPricingIssueCooldownFromCyclesBackfill.Params(
                cooldownStartsOnOrAfter = NOW.minusDays(15).toString(),
                cooldownStartsBefore = NOW.minusDays(5).toString(),
            ),
        )

        assertThat(findCooldownExpirations(brandToken)).isNotNull()
        assertThat(findCooldownExpirations(earlyBrandToken)).isNull()
        assertThat(findCooldownExpirations(lateBrandToken)).isNull()
    }

    @Test
    fun `cycle created bounds restrict the run to one cycle load`() {
        val earlierLoadBrandToken = Token.generate<BRAND>()
        clock.setNow(NOW.minusDays(3))
        createClosedCycle(earlierLoadBrandToken, WSP_ENFORCEMENT, NOW.minusDays(10))
        clock.setNow(NOW.minusDays(1))
        createClosedCycle(brandToken, WSP_ENFORCEMENT, NOW.minusDays(10))
        val laterLoadBrandToken = Token.generate<BRAND>()
        clock.setNow(NOW)
        createClosedCycle(laterLoadBrandToken, WSP_ENFORCEMENT, NOW.minusDays(10))

        runBackfill(
            params = BrandPricingIssueCooldownFromCyclesBackfill.Params(
                cycleCreatedOnOrAfter = NOW.minusDays(2).toString(),
                cycleCreatedBefore = NOW.minusHours(12).toString(),
            ),
        )

        assertThat(findCooldownExpirations(brandToken)).isNotNull()
        assertThat(findCooldownExpirations(earlierLoadBrandToken)).isNull()
        assertThat(findCooldownExpirations(laterLoadBrandToken)).isNull()
    }

    @Test
    fun `brandTokens and programs restrict the run`() {
        val otherBrandToken = Token.generate<BRAND>()
        createClosedCycle(brandToken, WSP_ENFORCEMENT, NOW.minusDays(10))
        createClosedCycle(otherBrandToken, WSP_ENFORCEMENT, NOW.minusDays(10))
        val remediationBrandToken = Token.generate<BRAND>()
        createClosedCycle(remediationBrandToken, OVERPRICE_REMEDIATION, NOW.minusDays(10))

        runBackfill(
            params = BrandPricingIssueCooldownFromCyclesBackfill.Params(
                brandTokens = listOf(brandToken, remediationBrandToken).joinToString(",") { it.id },
                programs = WSP_ENFORCEMENT.name,
            ),
        )

        assertThat(findCooldownExpirations(brandToken)).isNotNull()
        assertThat(findCooldownExpirations(otherBrandToken)).isNull()
        assertThat(findCooldownExpirations(remediationBrandToken)).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `dry run logs the diff and writes nothing`() {
        val currentExpiresAt = NOW.plusDays(5)
        seedCooldown(brandToken, mapOf(WSP_ENFORCEMENT to currentExpiresAt))
        val cooldownStartsAt = NOW.minusDays(10)
        val cycleToken = createClosedCycle(brandToken, WSP_ENFORCEMENT, cooldownStartsAt)

        runBackfill(dryRun = true)

        assertThat(findCooldownExpirations(brandToken)).isEqualTo(mapOf(WSP_ENFORCEMENT to currentExpiresAt))
        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "cooldown_restored_from_cycle" }
        assertThat(logEntry?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "cycleToken" to cycleToken.id,
                "dryRun" to true,
                "changes" to mapOf(
                    WSP_ENFORCEMENT.name to "$currentExpiresAt -> ${cooldownStartsAt.plusDays(90)}",
                    MSRP_ENFORCEMENT.name to "null -> ${cooldownStartsAt.plusDays(90)}",
                    AMAZON_ENFORCEMENT.name to "null -> ${cooldownStartsAt.plusDays(90)}",
                    OVERPRICE_REMEDIATION.name to "null -> ${cooldownStartsAt.plusDays(30)}",
                    UNDERPRICE_REMEDIATION.name to "null -> ${cooldownStartsAt.plusDays(30)}",
                ),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `batch summary counts a brand with several restored cycles once`() {
        createClosedCycle(brandToken, WSP_ENFORCEMENT, NOW.minusDays(20))
        createClosedCycle(brandToken, OVERPRICE_REMEDIATION, NOW.minusDays(5))

        runBackfill(dryRun = true)

        val summary = TestInfoAppender.takeLastEntryContaining {
            it.message == "BrandPricingIssueCooldownFromCyclesBackfill: batch completed"
        }
        assertThat(summary?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata("dryRun" to true, "cycles" to 2, "changedBrands" to 1, "ADDED" to 2),
        )
    }

    private fun createClosedCycle(
        cycleBrandToken: Token<BRAND>,
        program: PricingProgram,
        cooldownStartsAt: DateTime,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = cycleTestHelper.createCycle(
        brandToken = cycleBrandToken,
        program = program,
        windowStart = cooldownStartsAt.minusDays(30),
        windowEnd = cooldownStartsAt,
        cooldownStartsAt = cooldownStartsAt,
    )

    private fun seedCooldown(cooldownBrandToken: Token<BRAND>, expirations: Map<PricingProgram, DateTime>) {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = cooldownBrandToken,
                cooldownPrograms = expirations.keys,
                cooldownExpirations = expirations,
            )
        }
    }

    private fun findCooldownExpirations(cooldownBrandToken: Token<BRAND>): Map<PricingProgram, DateTime>? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, cooldownBrandToken)?.cooldownExpirations
        }

    private fun findCooldownTypes(cooldownBrandToken: Token<BRAND>): Map<PricingProgram, CooldownType>? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, cooldownBrandToken)?.cooldownTypes
        }

    private fun runBackfill(
        params: BrandPricingIssueCooldownFromCyclesBackfill.Params = BrandPricingIssueCooldownFromCyclesBackfill.Params(),
        dryRun: Boolean = false,
    ) {
        backfila.runBackfill<BrandPricingIssueCooldownFromCyclesBackfill, BrandPricingIssueCooldownFromCyclesBackfill.Params>(
            dryRun = dryRun,
            params = params,
        )
    }
}
