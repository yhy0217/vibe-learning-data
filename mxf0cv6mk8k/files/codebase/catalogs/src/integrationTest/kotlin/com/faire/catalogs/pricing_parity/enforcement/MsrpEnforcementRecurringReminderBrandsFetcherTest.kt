package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderBrandsFetcher
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_FRESHNESS_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementRecurringReminderBrandsFetcherTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandsFetcher: MsrpEnforcementRecurringReminderBrandsFetcher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    private val now = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)
    private val deadlineDays = 14
    private val freshnessDays = 30

    @BeforeEach
    fun setUp() {
        clock.setNow(now)
        settingsMutator.writeSingleValue(MSRP_RECURRING_REMINDER_ENABLED, true)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, deadlineDays.toLong())
        settingsMutator.writeSingleValue(MSRP_RECURRING_REMINDER_FRESHNESS_DAYS, freshnessDays.toLong())
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `brand with a downranked product and no prior reminder is returned`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `returns empty when the recurring cadence is disabled`() {
        settingsMutator.writeSingleValue(MSRP_RECURRING_REMINDER_ENABLED, false)
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `enforcement disabled brand is excluded`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand reminded within the freshness window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        recordRecurringReminderSent(brandToken, at = now.minusDays(freshnessDays - 1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand last reminded before the freshness window is returned again`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        recordRecurringReminderSent(brandToken, at = now.minusDays(freshnessDays + 1))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand whose product is not yet past the deadline is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken, readyForActionsAt = now.minusDays(deadlineDays - 1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose open MSRP cycle has a stored deadline still ahead is excluded`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = now.minusDays(deadlineDays + 6)
        createDownrankEligibleIssue(brandToken, readyForActionsAt = readyForActionsAt)
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = PricingProgram.MSRP_ENFORCEMENT,
                windowStart = readyForActionsAt,
                computedAt = readyForActionsAt,
                actionDeadlineAt = now.plusDays(3),
            )
        }

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `returns empty when no candidate brands exist`() {
        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with a recent appeal-decision email is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        createAppeal(brandToken, decisionEmailSentAt = now.minusDays(freshnessDays - 1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with an open appeal under review is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        seedAppeal(brandToken)

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose appeal-decision email predates the freshness window is returned`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        createAppeal(brandToken, decisionEmailSentAt = now.minusDays(freshnessDays + 1))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand with an appeal but no decision email yet is returned`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        createAppeal(brandToken, decisionEmailSentAt = null)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand whose appeal has been decided is still returned`() {
        val brandToken = Token.generate<BRAND>()
        createDownrankEligibleIssue(brandToken)
        seedAppeal(brandToken, decision = CatalogMsrpAppealDecision.REJECTED)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    private fun recordRecurringReminderSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER, at)
    }

    private fun seedAppeal(
        brandToken: Token<BRAND>,
        decision: CatalogMsrpAppealDecision? = null,
    ) {
        transactor.callPrimary { session ->
            val appeal = appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>(),
            )
            if (decision != null) {
                appeal.setDecision(
                    session = session,
                    decision = decision,
                    decidedByUserToken = Token.generate<USER>(),
                    adminComment = null,
                    decidedAt = clock.currentDateTime(),
                )
            }
        }
    }

    private fun createDownrankEligibleIssue(
        brandToken: Token<BRAND>,
        readyForActionsAt: DateTime = now.minusDays(deadlineDays + 6),
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = readyForActionsAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }

    private fun createAppeal(
        brandToken: Token<BRAND>,
        decisionEmailSentAt: DateTime?,
    ) {
        transactor.callPrimary { session ->
            val appeal = appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = Token.generate(),
            )
            appeal.setDecision(
                session = session,
                decision = CatalogMsrpAppealDecision.REJECTED,
                decidedByUserToken = Token.generate(),
                adminComment = null,
                decidedAt = clock.currentDateTime(),
            )
            if (decisionEmailSentAt != null) {
                appeal.stampDecisionEmailSentAt(session, decisionEmailSentAt)
            }
        }
    }
}
