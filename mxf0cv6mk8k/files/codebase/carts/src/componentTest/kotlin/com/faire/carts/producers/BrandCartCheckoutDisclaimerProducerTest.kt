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
import com.faire.localization.NoopStringTranslatorModule
import com.faire.localization.StringTranslator
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.Disclaimer
import com.faire.settings.DefaultSettingsModule
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartCheckoutDisclaimerProducerTest {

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
        }
    }

    @Inject
    private lateinit var producer: BrandCartCheckoutDisclaimerProducer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @Test
    fun `getDisclaimer returns empty map when no reasons apply`() {
        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to NotApplicable,
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getDisclaimer returns empty map when no brand carts exist`() {
        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getDisclaimer returns disclaimer for blocked exclusivity`() {
        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to BlockedExclusivity,
            ),
        )

        assertThat(result).containsOnlyKeys(brandCartToken)
        assertThat(result.getValue(brandCartToken).message)
            .isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.message"))
        assertThat(result.getValue(brandCartToken).helpText)
            .isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"))
        assertThat(result.getValue(brandCartToken).helpLink).isEqualTo("https://www.faire.com/support/articles/18543447335451?section=7")
        assertThat(result.getValue(brandCartToken).backgroundColor).isEqualTo("#F7F7F7")
    }

    @Test
    fun `getDisclaimer returns disclaimer for above maximum`() {
        val amountOverMaximum = moneyOf(10_00L, "USD")

        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to AboveMaximum(amountOverMaximum),
            ),
        )

        assertThat(result).containsOnlyKeys(brandCartToken)
        assertThat(result.getValue(brandCartToken).message)
            .isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.above_maximum.message", "$10.00"))
        assertThat(result.getValue(brandCartToken).backgroundColor).isEqualTo("#F7F7F7")
    }

    @Test
    fun `getDisclaimer returns disclaimer for on vacation for non-mobile clients`() {
        val vacationEndDate = clock.currentDateTime().plusDays(7)

        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to OnVacation(vacationEndDate),
            ),
        )

        assertThat(result).containsOnlyKeys(brandCartToken)
        assertThat(result.getValue(brandCartToken).message)
            .isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.on_vacation.message", vacationEndDate))
        assertThat(result.getValue(brandCartToken).backgroundColor).isEqualTo("#F7F7F7")
    }

    @Test
    fun `getDisclaimer returns no disclaimer for on vacation for mobile clients`() {
        val vacationEndDate = clock.currentDateTime().plusDays(7)

        val result = actionScopedRequestInformationProvider.asMobileClient(enterActionScope = true) {
            produceDisclaimer(
                checkoutBlockedReasonByBrandCartToken = mapOf(
                    brandCartToken to OnVacation(vacationEndDate),
                ),
            )
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `getDisclaimer returns disclaimer for region restriction`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to RegionRestricted)
        val result = produceDisclaimer(checkoutBlockedReasonByBrandCartToken)

        assertThat(result).containsOnlyKeys(brandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.region_restriction.message"))
            assertThat(helpText).isNull()
            assertThat(helpLink).isNull()
            assertThat(backgroundColor).isEqualTo("#F7F7F7")
        }
    }

    @Test
    fun `getDisclaimer returns disclaimer for platform restriction`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to PlatformRestricted)
        val result = produceDisclaimer(checkoutBlockedReasonByBrandCartToken)

        assertThat(result).containsOnlyKeys(brandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.platform_restriction.message"))
            assertThat(helpText).isNull()
            assertThat(helpLink).isNull()
            assertThat(backgroundColor).isEqualTo("#F7F7F7")
        }
    }

    @Test
    fun `getDisclaimer returns disclaimer for business-use buyer restriction`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to BusinessUseBuyerRestricted)
        val result = produceDisclaimer(checkoutBlockedReasonByBrandCartToken)

        assertThat(result).containsOnlyKeys(brandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.business_use_buyer_restriction.message"))
            assertThat(helpText).isNull()
            assertThat(helpLink).isNull()
            assertThat(backgroundColor).isEqualTo("#F7F7F7")
        }
    }

    @Test
    fun `getDisclaimer returns disclaimer for inactive brand`() {
        val checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to BrandInactive)
        val result = produceDisclaimer(checkoutBlockedReasonByBrandCartToken)

        assertThat(result).containsOnlyKeys(brandCartToken)
        with(result.getValue(brandCartToken)) {
            assertThat(message).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.inactive_brand.message"))
            assertThat(helpText).isNull()
            assertThat(helpLink).isNull()
            assertThat(backgroundColor).isEqualTo("#F7F7F7")
        }
    }

    @Test
    fun `getDisclaimer returns no disclaimer for below minimum and needs review`() {
        val brandCartToken1 = Token.generate<BRAND_CART>()
        val brandCartToken2 = Token.generate<BRAND_CART>()

        val result = produceDisclaimer(
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken1 to BelowMinimum(brandToken, isFaireSourceBrand = false, isFaireSourceRetailer = false),
                brandCartToken2 to NeedsReview,
            ),
        )

        assertThat(result).isEmpty()
    }

    private fun produceDisclaimer(
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
    ): Map<Token<BRAND_CART>, Disclaimer> {
        return producer.getDisclaimer(checkoutBlockedReasonByBrandCartToken)
    }
}
