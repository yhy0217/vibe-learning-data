package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.AMAZON
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.issue_cycle.service.ActionDeadlineStamp
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.concurrent.TimeUnit

private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"
private const val RESOLUTION_DEADLINE_DAYS = 8
private const val ENFORCEMENT_BLOCK_DAYS = 14
private const val REMEDIATION_COOLDOWN_DAYS = 30
private const val EXEMPTION_DAYS = 365

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssuesCycleServiceActionDeadlineTest {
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
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
    }

    @ParameterizedTest
    @EnumSource(StampedEnforcementProgram::class)
    fun `stampActionDeadline moves the open-cycle block of a batch-opened cycle to the action deadline`(
        enforcement: StampedEnforcementProgram,
    ) {
        val cycleToken = openBatchCycle(enforcement.source)
        val readyForActionsAt = clock.currentDateTime().plusHours(1)
        createPendingIssue(readyForActionsAt, enforcement.source)
        val actionDeadlineAt = readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)

        assertThat(stampActionDeadline(cycleToken)).isEqualTo(ActionDeadlineStamp.STAMPED)

        with(stampFields(cycleToken)) {
            assertThat(program).isEqualTo(enforcement.program)
            assertThat(this.actionDeadlineAt).isEqualTo(actionDeadlineAt)
            assertThat(metadata.cooldownBlockExpiresAt).isEqualTo(actionDeadlineAt)
        }
        assertThat(cooldownExpirations()).isEqualTo(expirationsForAllPrograms(actionDeadlineAt))
    }

    @Test
    fun `stampActionDeadline keeps an exemption that does not match the stored block`() {
        val exemptionExpiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS)
        seedCooldown(mapOf(WSP_ENFORCEMENT to exemptionExpiresAt))
        val cycleToken = openBatchCycle()
        val readyForActionsAt = clock.currentDateTime().plusHours(1)
        createPendingIssue(readyForActionsAt)

        stampActionDeadline(cycleToken)

        assertThat(cooldownExpirations()).isEqualTo(
            expirationsForAllPrograms(readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)) +
                (WSP_ENFORCEMENT to exemptionExpiresAt),
        )
    }

    @Test
    fun `stampActionDeadline stamps a cycle without a stored block and leaves the cooldowns alone`() {
        val now = clock.currentDateTime()
        val cooldownExpiresAt = now.plusDays(REMEDIATION_COOLDOWN_DAYS)
        seedCooldown(mapOf(OVERPRICE_REMEDIATION to cooldownExpiresAt))
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = now,
                computedAt = now,
            ).token
        }
        val readyForActionsAt = now.plusHours(1)
        createPendingIssue(readyForActionsAt)

        assertThat(stampActionDeadline(cycleToken)).isEqualTo(ActionDeadlineStamp.STAMPED)

        with(stampFields(cycleToken)) {
            assertThat(actionDeadlineAt).isEqualTo(readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS))
            assertThat(metadata.cooldownBlockExpiresAt).isNull()
        }
        assertThat(cooldownExpirations()).isEqualTo(mapOf(OVERPRICE_REMEDIATION to cooldownExpiresAt))
    }

    @Test
    fun `stampActionDeadline in a dry run moves neither the deadline nor the block`() {
        val cycleToken = openBatchCycle()
        createPendingIssue(clock.currentDateTime().plusHours(1))
        val fieldsBefore = stampFields(cycleToken)
        val expirationsBefore = cooldownExpirations()

        assertThat(stampActionDeadline(cycleToken, dryRun = true)).isEqualTo(ActionDeadlineStamp.STAMPED)

        assertThat(stampFields(cycleToken)).isEqualTo(fieldsBefore)
        assertThat(fieldsBefore.actionDeadlineAt).isNull()
        assertThat(expirationsBefore)
            .isEqualTo(expirationsForAllPrograms(clock.currentDateTime().plusDays(ENFORCEMENT_BLOCK_DAYS)))
        assertThat(cooldownExpirations()).isEqualTo(expirationsBefore)
    }

    @Test
    fun `stampActionDeadline returns ALREADY_SET and does not move the block again`() {
        val cycleToken = openBatchCycle()
        createPendingIssue(clock.currentDateTime().plusHours(1))
        stampActionDeadline(cycleToken)
        val fieldsAfterFirstStamp = stampFields(cycleToken)
        val expirationsAfterFirstStamp = cooldownExpirations()
        clock.advance(1, TimeUnit.DAYS)
        createPendingIssue(clock.currentDateTime())

        assertThat(stampActionDeadline(cycleToken)).isEqualTo(ActionDeadlineStamp.ALREADY_SET)

        assertThat(stampFields(cycleToken)).isEqualTo(fieldsAfterFirstStamp)
        assertThat(cooldownExpirations()).isEqualTo(expirationsAfterFirstStamp)
    }

    @Test
    fun `stampActionDeadline moves the block to a deadline that has already passed so it stops blocking`() {
        val cycleToken = openBatchCycle()
        val readyForActionsAt = clock.currentDateTime()
        createPendingIssue(readyForActionsAt)
        clock.advance(RESOLUTION_DEADLINE_DAYS + 1L, TimeUnit.DAYS)
        val actionDeadlineAt = readyForActionsAt.plusDays(RESOLUTION_DEADLINE_DAYS)

        assertThat(stampActionDeadline(cycleToken)).isEqualTo(ActionDeadlineStamp.STAMPED)

        assertThat(stampFields(cycleToken).metadata.cooldownBlockExpiresAt).isEqualTo(actionDeadlineAt)
        assertThat(cooldownExpirations()).isEqualTo(expirationsForAllPrograms(actionDeadlineAt))
        assertThat(cooldownService.getCooldowns(brandToken).blockedPrograms).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            assertThat(cooldownService.blockedPrograms(session, brandToken)).isEmpty()
        }
    }

    private fun openBatchCycle(
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> {
        val runAt = clock.currentDateTime()
        val run = MsrpViolationBatchRun(
            runId = "$DAG_ID/${runAt.millis}",
            runAt = runAt,
            ingestedAt = runAt,
            issueCount = 1,
            createdCount = 1,
        )
        return service.openCycleForBatch(brandToken, listOf(batchIssue(source)), DAG_ID, run)!!
    }

    private fun batchIssue(source: ProductUniverseProductOptionPriceSource): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = brandToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productToken = Token.generate<PRODUCT>(),
        referenceMsrpCents = REFERENCE_MSRP_CENTS,
        currency = CURRENCY,
        pageOptionToken = null,
        canonicalCrawlToken = null,
        capturedAt = clock.currentDateTime().minusDays(1),
        status = PENDING,
        rankingScore = null,
        isEgregious = true,
        sourceUrl = null,
        sellerRelationship = null,
        source = source,
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )

    private fun createPendingIssue(
        readyForActionsAt: DateTime,
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = REFERENCE_MSRP_CENTS, currency = CURRENCY),
                source = source,
                issueType = OVERPRICED,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(1),
                status = PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }

    private fun stampActionDeadline(
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        dryRun: Boolean = false,
    ): ActionDeadlineStamp = transactor.callPrimary { session ->
        service.stampActionDeadline(session, BrandPricingIssueCycleQueries.findByToken(session, cycleToken), dryRun)
    }

    private fun stampFields(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): StampFields =
        transactor.callPrimaryReadOnly { session ->
            val dbCycle = BrandPricingIssueCycleQueries.findByToken(session, cycleToken)
            StampFields(
                program = dbCycle.program,
                actionDeadlineAt = dbCycle.actionDeadlineAt,
                metadata = dbCycle.metadata,
            )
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

    private fun cooldownExpirations(): Map<PricingProgram, DateTime> =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)!!.cooldownExpirations
        }

    private fun expirationsForAllPrograms(expiresAt: DateTime): Map<PricingProgram, DateTime> =
        PricingProgram.entries.associateWith { expiresAt }
}

internal enum class StampedEnforcementProgram(
    val source: ProductUniverseProductOptionPriceSource,
    val program: PricingProgram,
) {
    MSRP(BRAND_WEBSITE, MSRP_ENFORCEMENT),
    AMAZON_LISTING(AMAZON, AMAZON_ENFORCEMENT),
}

private data class StampFields(
    val program: PricingProgram,
    val actionDeadlineAt: DateTime?,
    val metadata: BrandPricingIssueCycleMetadata,
)
