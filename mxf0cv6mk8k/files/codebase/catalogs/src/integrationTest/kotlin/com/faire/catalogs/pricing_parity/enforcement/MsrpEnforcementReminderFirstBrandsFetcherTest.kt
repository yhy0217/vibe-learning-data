package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrandsFetcher
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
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

private const val RESOLUTION_DEADLINE_DAYS = 8L
private const val REMINDER_DAYS_BEFORE_DEADLINE = 4L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementReminderFirstBrandsFetcherTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandsFetcher: MsrpEnforcementReminderFirstBrandsFetcher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    private val now = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

    @BeforeEach
    fun setUp() {
        clock.setNow(now)
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS, 2L)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, RESOLUTION_DEADLINE_DAYS)
        settingsMutator.writeSingleValue(EGREGIOUS_REMINDER_FIRST_DAYS_BEFORE_DEADLINE, REMINDER_DAYS_BEFORE_DEADLINE)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `brand sent outreach 4 days ago without an extension is due for the reminder`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand sent outreach on another day without an extension is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(5))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with a stamped issue but no outreach send is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, readyForActionsAt = now.minusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `extended deadline moves the reminder off day 4`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(4)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(10))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand is due for the reminder 4 days before its extended deadline`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(10)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `extended brand whose issues were captured before the lookback is due 4 days before its deadline`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(20)
        createOutreachRound(brandToken, outreachAt = outreachAt, capturedAt = now.minusDays(45))
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `extended brand whose outreach went out more than two months ago is due 4 days before its deadline`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(70)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `extended brand whose issues were captured before the lookback is excluded with stored deadlines off`() {
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013, false)
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(20)
        createOutreachRound(brandToken, outreachAt = outreachAt, capturedAt = now.minusDays(45))
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand that got the first reminder earlier in a long extended round is excluded`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(70)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))
        recordReminderFirstSent(brandToken, at = outreachAt.plusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose first reminder from an earlier round is within the cap is due in its open cycle`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(10)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(4))
        recordReminderFirstSent(brandToken, at = outreachAt.minusDays(30))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `enforcement disabled brand is excluded`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(4))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand that already got the first reminder within the cap is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(4))
        recordReminderFirstSent(brandToken, at = now.minusDays(1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with only a pending issue older than the lookback window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(4), capturedAt = now.minusDays(45))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `returns empty when no candidate brands exist`() {
        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    private fun recordReminderFirstSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, at)
    }

    private fun createOpenMsrpCycle(brandToken: Token<BRAND>, windowStart: DateTime, actionDeadlineAt: DateTime) {
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = windowStart,
                computedAt = now,
                actionDeadlineAt = actionDeadlineAt,
            )
        }
    }

    private fun createOutreachRound(
        brandToken: Token<BRAND>,
        outreachAt: DateTime,
        capturedAt: DateTime = outreachAt.minusDays(1),
    ) {
        createPendingIssue(brandToken, readyForActionsAt = outreachAt, capturedAt = capturedAt)
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, outreachAt)
    }

    private fun createPendingIssue(
        brandToken: Token<BRAND>,
        readyForActionsAt: DateTime,
        capturedAt: DateTime = readyForActionsAt.minusDays(1),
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
                capturedAt = capturedAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }
}
