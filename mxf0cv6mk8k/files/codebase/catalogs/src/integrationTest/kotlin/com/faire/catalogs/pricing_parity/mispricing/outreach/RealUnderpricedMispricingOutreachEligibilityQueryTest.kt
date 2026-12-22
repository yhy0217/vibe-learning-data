package com.faire.catalogs.pricing_parity.mispricing.outreach
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.UnderpricedMispricingOutreachEligibilityQuery
import com.faire.catalogs.settings.PricingResolutionSettings.OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_CAP_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS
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
internal class RealUnderpricedMispricingOutreachEligibilityQueryTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var query: UnderpricedMispricingOutreachEligibilityQuery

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
        settingsMutator.writeSingleValue(UNDERPRICED_OUTREACH_CAP_DAYS, 60L)
        settingsMutator.writeSingleValue(OVERPRICE_TO_UNDERPRICE_COOLDOWN_DAYS, 30L)
        settingsMutator.writeSingleValue(UNDERPRICED_OUTREACH_REMINDER_OFFSET_DAYS, 7L)
    }

    @Test
    fun `eligible underpriced brand returns row with pending count`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)

        val rows = query.loadRows()

        assertThat(rows).hasSize(1)
        assertThat(rows.single().brandToken).isEqualTo(brandToken)
        assertThat(rows.single().pendingIssueCount).isEqualTo(2L)
    }

    @Test
    fun `enforcement-enabled brand is still eligible (not gated on enforcement toggle)`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)

        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadRows()).hasSize(1)
    }

    @Test
    fun `underpriced brand within its own cap is excluded`() {
        val brandToken = Token.generate<BRAND>()
        // Underpriced sent 30 days ago — inside the 60-day underpriced cap window.
        recordUnderpricedOutreachSent(brandToken, daysAgo = 30)

        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `underpriced brand within overpriced cross-motion cooldown is excluded`() {
        val brandToken = Token.generate<BRAND>()
        // Overpriced outreach sent 10 days ago — inside the 30-day cross-motion cooldown.
        recordOverpricedOutreachSent(brandToken, daysAgo = 10)

        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand with active non-egregious overpricing is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand with active egregious overpricing is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            isEgregious = true,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand with unresolved overpriced REVIEW_REQUIRED issue is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `brand whose only overpriced issue is RESOLVED is eligible`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )

        assertThat(query.loadRows()).hasSize(1)
    }

    @Test
    fun `brand with only underpriced REVIEW_REQUIRED rows is excluded (no PENDING)`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `underpriced pending outside lookback window is excluded`() {
        val brandToken = Token.generate<BRAND>()
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(45), // lookback is 30 days
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `loadRows returns empty when no candidate brands exist`() {
        assertThat(query.loadRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows returns row when outreach was sent on the offset day and rows are still pending`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 7)
        createUnderpricedPending(brandToken, count = 2)

        val rows = query.loadReminderRows()

        assertThat(rows).hasSize(1)
        assertThat(rows.single().brandToken).isEqualTo(brandToken)
        assertThat(rows.single().pendingIssueCount).isEqualTo(2L)
    }

    @Test
    fun `loadReminderRows still returns brand whose due day was missed`() {
        val brandToken = Token.generate<BRAND>()
        // Past the 7-day offset: a run skipped on the due day must not strand the reminder.
        recordUnderpricedOutreachSent(brandToken, daysAgo = 9)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows().map { it.brandToken }).containsExactly(brandToken)
    }

    @Test
    fun `loadReminderRows excludes brand whose outreach is more recent than the offset`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 5)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows excludes brand within the overpriced cross-motion cooldown`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 10)
        // Overpriced outreach 3 days ago — inside the 30-day cooldown — even though those rows are now resolved.
        recordOverpricedOutreachSent(brandToken, daysAgo = 3)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows returns brand once the overpriced cooldown has expired`() {
        val brandToken = Token.generate<BRAND>()
        // The cooldown defers the reminder rather than dropping it: still due once the 30-day window passes.
        recordUnderpricedOutreachSent(brandToken, daysAgo = 40)
        recordOverpricedOutreachSent(brandToken, daysAgo = 35)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows().map { it.brandToken }).containsExactly(brandToken)
    }

    @Test
    fun `loadReminderRows excludes brand whose outreach predates the repeat-outreach cap`() {
        val brandToken = Token.generate<BRAND>()
        // Older than the 60-day cap: this brand is due a fresh outreach, not a reminder.
        recordUnderpricedOutreachSent(brandToken, daysAgo = 70)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows excludes brand already reminded for that outreach`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 7)
        recordUnderpricedReminderSent(brandToken, daysAgo = 0)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows returns brand whose only reminder predates the current outreach`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedReminderSent(brandToken, daysAgo = 50)
        recordUnderpricedOutreachSent(brandToken, daysAgo = 10)
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows().map { it.brandToken }).containsExactly(brandToken)
    }

    @Test
    fun `loadReminderRows excludes brand that resolved its underpriced rows`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 7)
        createPricingIssues(
            brandToken = brandToken,
            count = 2,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows excludes brand that never received the outreach`() {
        val brandToken = Token.generate<BRAND>()
        createUnderpricedPending(brandToken, count = 2)

        assertThat(query.loadReminderRows()).isEmpty()
    }

    @Test
    fun `loadReminderRows excludes brand whose overpricing became unresolved after the outreach`() {
        val brandToken = Token.generate<BRAND>()
        recordUnderpricedOutreachSent(brandToken, daysAgo = 7)
        createUnderpricedPending(brandToken, count = 2)
        createPricingIssues(
            brandToken = brandToken,
            count = 1,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )

        assertThat(query.loadReminderRows()).isEmpty()
    }

    private fun recordUnderpricedOutreachSent(brandToken: Token<BRAND>, daysAgo: Int) {
        msrpEmailSendTrackingService.stampSend(
            brandToken,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED,
            now.minusDays(daysAgo),
        )
    }

    private fun recordOverpricedOutreachSent(brandToken: Token<BRAND>, daysAgo: Int) {
        msrpEmailSendTrackingService.stampSend(
            brandToken,
            MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED,
            now.minusDays(daysAgo),
        )
    }

    private fun recordUnderpricedReminderSent(brandToken: Token<BRAND>, daysAgo: Int) {
        msrpEmailSendTrackingService.stampSend(
            brandToken,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER,
            now.minusDays(daysAgo),
        )
    }

    private fun createUnderpricedPending(brandToken: Token<BRAND>, count: Int) {
        createPricingIssues(
            brandToken = brandToken,
            count = count,
            capturedAt = now.minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )
    }

    private fun createPricingIssues(
        brandToken: Token<BRAND>,
        count: Int,
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        issueType: ProductUniverseProductOptionPriceIssueType,
        isEgregious: Boolean? = null,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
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
                    isEgregious = isEgregious,
                ).token
            }
        }
    }
}
