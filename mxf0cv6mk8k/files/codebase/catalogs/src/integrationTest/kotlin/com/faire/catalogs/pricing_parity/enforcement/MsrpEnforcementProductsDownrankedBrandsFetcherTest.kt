package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrandsFetcher
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementProductsDownrankedBrandsFetcherTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandsFetcher: MsrpEnforcementProductsDownrankedBrandsFetcher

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
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `brand sent outreach 8 days ago without an extension is due for the downranked email`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(8))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `downranked email is sent even when the first reminder was never sent`() {
        val brandToken = Token.generate<BRAND>()
        // Only the outreach round exists (no first-reminder send); the downranked email is independent.
        createOutreachRound(brandToken, outreachAt = now.minusDays(8))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand whose deadline is still ahead is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(7))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose deadline day passed without the downranked email gets it on the next run`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(10))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand that already got the downranked email after its deadline is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(10))
        recordProductsDownrankedSent(brandToken, at = now.minusDays(2))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with a stamped issue but no outreach send is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, readyForActionsAt = now.minusDays(8))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose only outreach is from an earlier round is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, readyForActionsAt = now.minusDays(10))
        recordOutreachSent(brandToken, at = now.minusMonths(3))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `extended deadline holds the downranked email past day 8`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(8)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now.plusDays(6))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand is due for the downranked email on its extended deadline day`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(14)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `extended brand whose issues were captured before the lookback is due on its deadline day`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(22)
        createOutreachRound(brandToken, outreachAt = outreachAt, capturedAt = now.minusDays(45))
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `extended brand whose outreach went out more than two months ago is due on its deadline day`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(75)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now)

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand that got the downranked email earlier in a long open round is not sent it again`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(100)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = outreachAt.plusDays(30))
        recordProductsDownrankedSent(brandToken, at = outreachAt.plusDays(30))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand whose downranked email from an earlier round is within the cap is due in its open cycle`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusDays(8)
        createOutreachRound(brandToken, outreachAt = outreachAt)
        createOpenMsrpCycle(brandToken, windowStart = outreachAt, actionDeadlineAt = now)
        recordProductsDownrankedSent(brandToken, at = outreachAt.minusDays(20))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `enforcement disabled brand is excluded`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(8))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with only a pending issue older than the lookback window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createOutreachRound(brandToken, outreachAt = now.minusDays(8), capturedAt = now.minusDays(45))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `returns empty when no candidate brands exist`() {
        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    private fun recordOutreachSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, at)
    }

    private fun recordProductsDownrankedSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED, at)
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
        recordOutreachSent(brandToken, at = outreachAt)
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
