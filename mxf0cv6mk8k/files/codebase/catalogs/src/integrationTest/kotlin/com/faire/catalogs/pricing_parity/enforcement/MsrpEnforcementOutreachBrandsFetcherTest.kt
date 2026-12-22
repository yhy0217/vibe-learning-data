package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrandsFetcher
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementOutreachBrandsFetcherTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandsFetcher: MsrpEnforcementOutreachBrandsFetcher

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
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `eligible enforcement brand is returned`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, capturedAt = now.minusDays(1))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `enforcement disabled brand is excluded`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, capturedAt = now.minusDays(1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with outreach sent within cap is excluded`() {
        val brandToken = Token.generate<BRAND>()
        // Sent 1 month ago — inside the 2-month cap window.
        recordOutreachSent(brandToken, at = now.minusMonths(1))
        createPendingIssue(brandToken, capturedAt = now.minusDays(1))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with outreach sent before cap window is included`() {
        val brandToken = Token.generate<BRAND>()
        // Sent 3 months ago — outside the 2-month cap window.
        recordOutreachSent(brandToken, at = now.minusMonths(3))
        createPendingIssue(brandToken, capturedAt = now.minusDays(1))

        assertThat(brandsFetcher.loadBrandTokens()).containsExactly(brandToken)
    }

    @Test
    fun `brand with only pending issue older than lookback window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        // Captured 45 days ago, but lookback is 30 days, so this brand has no in-window pending issue.
        createPendingIssue(brandToken, capturedAt = now.minusDays(45))

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `returns empty when no candidate brands exist`() {
        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `brand with only non-egregious pending issue is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, capturedAt = now.minusDays(1), isEgregious = false)

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    @Test
    fun `extended brand whose open cycle issues were captured before the lookback is not sent outreach again`() {
        val brandToken = Token.generate<BRAND>()
        val outreachAt = now.minusMonths(3)
        recordOutreachSent(brandToken, at = outreachAt)
        createPendingIssue(brandToken, capturedAt = outreachAt.minusDays(1), readyForActionsAt = outreachAt)
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = MSRP_ENFORCEMENT,
                windowStart = outreachAt,
                computedAt = now,
                actionDeadlineAt = now.plusDays(7),
            )
        }

        assertThat(brandsFetcher.loadBrandTokens()).isEmpty()
    }

    private fun recordOutreachSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, at)
    }

    private fun createPendingIssue(
        brandToken: Token<BRAND>,
        capturedAt: DateTime,
        isEgregious: Boolean? = true,
        readyForActionsAt: DateTime? = null,
    ) {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = productToken,
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }
}
