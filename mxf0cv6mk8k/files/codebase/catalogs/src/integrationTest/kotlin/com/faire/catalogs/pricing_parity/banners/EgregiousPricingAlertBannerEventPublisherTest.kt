package com.faire.catalogs.pricing_parity.banners
import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.SHOW
import com.faire.alert_banner.EgregiousPricingAlertBannerData
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.banners.service.EgregiousPricingAlertBannerEventPublisher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629
import com.faire.proto.data.AlertBannerType.MSRP_EGREGIOUS_PRICING_ENFORCEMENT
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousPricingAlertBannerEventPublisherTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productUniverseProductOptionPriceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var publisher: EgregiousPricingAlertBannerEventPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Test
    fun `maybePublishShow publishes SHOW carrying the resolution deadline`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime()
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = readyForActionsAt)
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.type).isEqualTo(MSRP_EGREGIOUS_PRICING_ENFORCEMENT)
        assertThat(event.brandToken).isEqualTo(brandToken)
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(readyForActionsAt.plusDays(8).millis)
        assertThat(data.hasUnresolvedPendingPricingIssues).isTrue()
    }

    @Test
    fun `maybePublishShow publishes SHOW with no deadline when no ready-for-actions timestamp exists`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = null)
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isNull()
        assertThat(data.hasUnresolvedPendingPricingIssues).isTrue()
    }

    @Test
    fun `maybePublishShow does not publish once the resolution deadline has passed`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(20),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishShow publishes SHOW when a fresh in-window issue exists alongside an out-of-window past-deadline issue`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(20),
            capturedAt = clock.currentDateTime().minusDays(40),
        )
        val freshReadyForActionsAt = clock.currentDateTime().minusDays(1)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = freshReadyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(2),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(freshReadyForActionsAt.plusDays(8).millis)
        assertThat(data.hasUnresolvedPendingPricingIssues).isTrue()
    }

    @Test
    fun `maybePublishShow publishes SHOW when an in-window before-deadline issue exists alongside a past-deadline issue`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(20),
            capturedAt = clock.currentDateTime().minusDays(5),
        )
        val activeReadyForActionsAt = clock.currentDateTime().minusDays(1)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = activeReadyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(2),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(activeReadyForActionsAt.plusDays(8).millis)
        assertThat(data.hasUnresolvedPendingPricingIssues).isTrue()
    }

    @Test
    fun `maybePublishShow does not publish when enforcement is disabled for the brand`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = clock.currentDateTime())
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishShow does not publish when the global alert toggle is disabled for the brand`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629, false)
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = clock.currentDateTime())
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishShow publishes for Amazon-sourced egregious issues`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(readyForActionsAt.plusDays(8).millis)
    }

    @Test
    fun `maybePublishShow does not publish when only egregious issues are APPEALED`() {
        val brandToken = Token.generate<BRAND>()
        createIssue(
            brandToken = brandToken,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = clock.currentDateTime(),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishHideIfNoActiveEgregiousAlert publishes HIDE when only egregious issues are APPEALED`() {
        val brandToken = Token.generate<BRAND>()
        createIssue(
            brandToken = brandToken,
            isEgregious = true,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = clock.currentDateTime(),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishHideIfNoActiveEgregiousAlert(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(HIDE)
    }

    @Test
    fun `maybePublishShow carries the open MSRP cycle's stored deadline once the stamped deadline has passed`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val storedDeadline = clock.currentDateTime().plusDays(3)
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = readyForActionsAt)
        cycleTestHelper.createOpenMsrpCycle(brandToken, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `maybePublishHideIfNoActiveEgregiousAlert keeps the banner while the stored deadline is ahead`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        createPendingIssue(brandToken, isEgregious = true, readyForActionsAt = readyForActionsAt)
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brandToken,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishHideIfNoActiveEgregiousAlert(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishShow does not publish when egregious pending issue is outside the lookback window`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime(),
            capturedAt = clock.currentDateTime().minusDays(31),
        )
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    @Test
    fun `maybePublishShow carries the stored deadline of an extended brand's issues captured before the lookback`() {
        val brandToken = Token.generate<BRAND>()
        val storedDeadline = clock.currentDateTime().plusDays(3)
        createExtendedRoundIssueCapturedBeforeLookback(brandToken, storedDeadline = storedDeadline)
        eventBus.clearAllEvents()

        publisher.maybePublishShow(brandToken)

        val event = eventBus.takeEvents<BrandAlertBannerEvent>().single()
        assertThat(event.operation).isEqualTo(SHOW)
        val data = gson.fromJson(event.data, EgregiousPricingAlertBannerData::class.java)
        assertThat(data.resolutionDueAtMillis).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `maybePublishHideIfNoActiveEgregiousAlert keeps an extended brand's banner for issues captured before the lookback`() {
        val brandToken = Token.generate<BRAND>()
        createExtendedRoundIssueCapturedBeforeLookback(brandToken, storedDeadline = clock.currentDateTime().plusDays(3))
        eventBus.clearAllEvents()

        publisher.maybePublishHideIfNoActiveEgregiousAlert(brandToken)

        assertThat(eventBus.takeEvents<BrandAlertBannerEvent>()).isEmpty()
    }

    private fun createExtendedRoundIssueCapturedBeforeLookback(brandToken: Token<BRAND>, storedDeadline: DateTime) {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(brandToken, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)
    }

    private fun createPendingIssue(
        brandToken: Token<BRAND>,
        isEgregious: Boolean,
        readyForActionsAt: DateTime? = null,
        capturedAt: DateTime = clock.currentDateTime(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return createIssue(
            brandToken = brandToken,
            isEgregious = isEgregious,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = readyForActionsAt,
            capturedAt = capturedAt,
            productOptionToken = productOptionToken,
            source = source,
        )
    }

    private fun createIssue(
        brandToken: Token<BRAND>,
        isEgregious: Boolean,
        status: ProductUniverseProductOptionPriceStatus,
        readyForActionsAt: DateTime? = null,
        capturedAt: DateTime = clock.currentDateTime(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return transactor.callPrimary { session ->
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = source,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = status,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            ).token
        }
    }
}
