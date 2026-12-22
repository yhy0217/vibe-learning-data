package com.faire.carts.producers

import com.faire.carts.CartsLocalizationModule
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.AboveMaximum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BelowMinimum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BlockedExclusivity
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BrandInactive
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.OnVacation
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.PlatformRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.RegionRestricted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.NoopStringTranslatorModule
import com.faire.localization.StringTranslator
import com.faire.metrics.NoOpMetricsModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.BrandCartPreview.Tooltip
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.Settings
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartCheckoutTooltipProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestClockModule())
            install(DefaultSettingsModule())
            install(NoopStringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(CartsLocalizationModule)
            install(FakeAmazonDynamoDbModule())
            install(FakeCaffeineProviderModule())
            install(FaireExecutorsModule())
            install(FakeMysqlModule)
            install(NoOpMetricsModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(MoneyModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            install(TestAudienceProfileLookupCacheModule)
            install(TestAudienceProfileDynamoModule)
        }
    }

    @Inject
    private lateinit var producer: BrandCartCheckoutTooltipProducer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var settings: Settings

    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @Test
    fun `producer returns brand cart preview with no tooltip when state is ready for checkout`() {
        assertThat(produceTooltip(checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to NotApplicable))).isEmpty()
    }

    @Test
    fun `producer shows checkout tooltip for on vacation state`() {
        val vacationEndDate = clock.currentDateTime().plusDays(7)
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to OnVacation(vacationEndDate)))
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(
                stringTranslator.get(
                    "cart.brand_cart_preview.checkout_tooltip.vacation.message",
                    vacationEndDate,
                ),
            )
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for below minimum state`() {
        val result = produceTooltip(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to BelowMinimum(
                    brandToken,
                    isFaireSourceBrand = false,
                    isFaireSourceRetailer = false,
                ),
            ),
        )
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.below_minimum.message"))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows Faire Source checkout tooltip for below minimum state`() {
        val result = produceTooltip(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to BelowMinimum(
                    brandToken,
                    isFaireSourceBrand = true,
                    isFaireSourceRetailer = true,
                ),
            ),
        )
        val minimum = moneyFormatter.format(settings.get(FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD), showCents = NONZERO)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.source_single_brand_below_minimum.message", minimum))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows Faire Source minimum in retailer currency for below minimum state`() {
        val result = produceTooltip(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to BelowMinimum(
                    brandToken,
                    isFaireSourceBrand = true,
                    isFaireSourceRetailer = true,
                ),
            ),
            currencyUnit = CAD,
        )
        val minimum = moneyFormatter.format(moneyOf(65_00L, CAD), showCents = NONZERO)
        assertThat(result.getValue(brandCartToken).message).isEqualTo(
            stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.source_single_brand_below_minimum.message", minimum),
        )
    }

    @Test
    fun `producer shows checkout tooltip for above maximum state`() {
        val amountOverMaximum = moneyOf(50_00L, "USD")
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to AboveMaximum(amountOverMaximum)))
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(
                stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.above_maximum.message", "$50.00"),
            )
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for needs review state`() {
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to NeedsReview))
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.needs_review.message"))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for blocked exclusivity state`() {
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to BlockedExclusivity))
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.message"))
            assertThat(ctaText).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"))
            assertThat(ctaUrl).isEqualTo("https://www.faire.com/support/articles/18543447335451?section=7")
        }
    }

    @Test
    fun `producer shows checkout tooltip for region restricted state`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to RegionRestricted)
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo("cart.brand_cart_checkout.disclaimer.region_restriction.message")
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for platform restricted state`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to PlatformRestricted)
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo("cart.brand_cart_checkout.disclaimer.platform_restriction.message")
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for business-use buyer restricted state`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to BusinessUseBuyerRestricted)
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo("cart.brand_cart_checkout.disclaimer.business_use_buyer_restriction.message")
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `producer shows checkout tooltip for inactive brand`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to BrandInactive)
        val result = produceTooltip(checkoutBlockedReasonByBrandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo("cart.brand_cart_checkout.disclaimer.inactive_brand.message")
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `no tooltips are populated for mobile clients`() {
        val allCheckoutBlockedReasons = listOf(
            OnVacation(clock.currentDateTime().plusDays(3)),
            BelowMinimum(Token.generate<BRAND>(), isFaireSourceBrand = false, isFaireSourceRetailer = false),
            AboveMaximum(moneyOf(100_00L, "USD")),
            NeedsReview,
            BlockedExclusivity,
            RegionRestricted,
            PlatformRestricted,
            BusinessUseBuyerRestricted,
            BrandInactive,
        )
        val checkoutBlockedReasonByBrandCartToken = allCheckoutBlockedReasons.associateBy { Token.generate<BRAND_CART>() }

        assertThat(produceTooltip(checkoutBlockedReasonByBrandCartToken)).hasSize(9)

        actionScopedRequestInformationProvider.asMobileClient(enterActionScope = true) {
            assertThat(produceTooltip(checkoutBlockedReasonByBrandCartToken)).isEmpty()
        }
    }

    private fun produceTooltip(
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        currencyUnit: CurrencyUnit = USD,
    ): Map<Token<BRAND_CART>, Tooltip> {
        return producer.produces(checkoutBlockedReasonByBrandCartToken, currencyUnit)
    }
}
