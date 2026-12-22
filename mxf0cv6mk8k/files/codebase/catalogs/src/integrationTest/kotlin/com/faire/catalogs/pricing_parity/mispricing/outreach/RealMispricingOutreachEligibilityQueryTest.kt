package com.faire.catalogs.pricing_parity.mispricing.outreach
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachEligibilityQuery
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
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
internal class RealMispricingOutreachEligibilityQueryTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var query: MispricingOutreachEligibilityQuery

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    private val now = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

    @BeforeEach
    fun setUp() {
        clock.setNow(now)
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
    }

    @Test
    fun `eligible brand returns row with pending count`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 3,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        val rows = query.loadRows()

        assertThat(rows).hasSize(1)
        assertThat(rows.single().brandToken).isEqualTo(brandToken)
        assertThat(rows.single().pendingIssueCount).isEqualTo(3L)
    }

    @Test
    fun `egregious pricing enforcement enabled brand is excluded`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)

        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand with REVIEW_REQUIRED row in window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand sent outreach within 6 months is excluded by cap`() {
        val brandToken = Token.generate<BRAND>()
        // Sent 5 months ago — inside the 6-month cap window.
        recordOverpricedOutreachSent(brandToken, at = now.minusMonths(5))

        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand sent outreach more than 6 months ago is included`() {
        val brandToken = Token.generate<BRAND>()
        // Sent 7 months ago — outside the 6-month cap window.
        recordOverpricedOutreachSent(brandToken, at = now.minusMonths(7))

        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        val rows = query.loadRows()
        assertThat(rows).hasSize(1)
        assertThat(rows.single().brandToken).isEqualTo(brandToken)
        assertThat(rows.single().pendingIssueCount).isEqualTo(2L)
    }

    @Test
    fun `brand with only PENDING rows outside lookback window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(45), // lookback is 30 days
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `loadRows returns empty when no candidate brands exist`() {
        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand with only underpriced pending rows is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `pending count includes Amazon-sourced rows`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        val rows = query.loadRows()

        assertThat(rows).hasSize(1)
        assertThat(rows.single().brandToken).isEqualTo(brandToken)
        assertThat(rows.single().pendingIssueCount).isEqualTo(3L)
    }

    private fun recordOverpricedOutreachSent(brandToken: Token<BRAND>, at: DateTime) {
        msrpEmailSendTrackingService.stampSend(brandToken, MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED, at)
    }

    private fun createPricingIssues(
        brandToken: Token<BRAND>,
        count: Int,
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        val productToken = Token.generate<PRODUCT>()
        return transactor.callPrimary { session ->
            (1..count).map {
                priceFactory.create(
                    session = session,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productToken = productToken,
                    brandToken = brandToken,
                    referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                    source = source,
                    issueType = issueType,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = capturedAt,
                    status = status,
                ).token
            }
        }
    }
}
