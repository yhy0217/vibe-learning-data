package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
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
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.localization.StringTranslator
import com.faire.metrics.NoOpMetricsModule
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.MoneyModule
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.FaireSourceCheckoutTooltip
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD
import com.faire.settings.SettingsMutator
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class FaireSourceCheckoutBlockedTooltipProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestClockModule())
            install(DefaultSettingsModule())
            install(CartsLocalizationModule)
            install(NoopStringTranslatorModule)
            install(ActionScopedRequestInformationModule)
            install(ActionScopedHttpServletRequestModule)
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(ActionScopedLocaleKeyModule())
            install(MoneyModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
            install(TestAudienceProfileLookupCacheModule)
            install(TestTracerModule)
            install(TestAudienceProfileDynamoModule)
            install(NoOpMetricsModule)
            install(FaireExecutorsModule())
            install(ActionScopedDeadlineModule)
        }
    }

    @Inject
    private lateinit var producer: FaireSourceCheckoutBlockedTooltipProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var clock: TestClock

    private val brandToken1 = Token.generate<BRAND>()
    private val brandToken2 = Token.generate<BRAND>()
    private val brandCartToken1 = Token.generate<BRAND_CART>()
    private val brandCartToken2 = Token.generate<BRAND_CART>()
    private val holdbackReviewState = FaireSourceCartReviewState(
        reviewInfo = null,
        multiUserSupportEnabled = false,
    )
    private val needsReviewState = FaireSourceCartReviewState(
        reviewInfo = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "Ada",
        ),
        multiUserSupportEnabled = true,
    )

    @Test
    fun `returns null when no brand carts are blocked`() {
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
            BrandCartFixture.create(token = brandCartToken2, brandToken = brandToken2),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = moneyOf(50_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = "Brand One"),
            brandToken2 to CartBrandFixture.create(token = brandToken2, name = "Brand Two"),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NotApplicable,
            brandCartToken2 to CheckoutBlockedReason.NotApplicable,
        )

        // Set minimum below the total
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns tooltip when brand cart needs review`() {
        val brandName = "Test Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NeedsReview,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_preview.checkout_tooltip.needs_review.message", brandName))
        assertThat(result.ctaText).isNull()
        assertThat(result.ctaUrl).isNull()
    }

    @Test
    fun `returns tooltip when brand is on vacation`() {
        val brandName = "Vacation Brand"
        val vacationEndDate = clock.currentDateTime().plusDays(7)
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.OnVacation(vacationEndDate),
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message)
            .isEqualTo(
                stringTranslator.get(
                    "cart.faire_source_brand_cart_preview.checkout_tooltip.vacation.message",
                    brandName,
                    vacationEndDate,
                ),
            )
        assertThat(result.ctaText).isNull()
        assertThat(result.ctaUrl).isNull()
    }

    @Test
    fun `returns tooltip when brand cart is blocked by exclusivity`() {
        val brandName = "Exclusive Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.BlockedExclusivity,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.exclusivity.message", brandName))
        assertThat(result.ctaText).isEqualTo(stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"))
        assertThat(result.ctaUrl).isEqualTo("https://www.faire.com/support/articles/18543447335451?section=7")
    }

    @Test
    fun `returns tooltip when brand cart is region restricted`() {
        val brandName = "Region Restricted Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.RegionRestricted,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result!!) {
            assertThat(message)
                .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.region_restriction.message", brandName))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `returns tooltip when brand cart is platform restricted`() {
        val brandName = "Platform Restricted Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.PlatformRestricted,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result!!) {
            assertThat(message)
                .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.platform_restriction.message", brandName))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `returns tooltip when brand cart is business-use buyer restricted`() {
        val brandName = "Business Use Restricted Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to BusinessUseBuyerRestricted,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result!!) {
            assertThat(message)
                .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.business_use_buyer_restriction.message", brandName))
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `returns tooltip when brand cart is above maximum`() {
        val brandName = "Above Maximum Brand"
        val amountOverMaximum = moneyOf(50_00L, "USD")
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(200_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.AboveMaximum(amountOverMaximum),
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result!!) {
            assertThat(message).isEqualTo(
                stringTranslator.get("cart.faire_source_brand_cart_preview.checkout_tooltip.above_maximum.message", brandName, "$50.00"),
            )
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }
    }

    @Test
    fun `ignores individual brand cart below minimum and checks Faire Source minimum instead`() {
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
            BrandCartFixture.create(token = brandCartToken2, brandToken = brandToken2),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(30_00L, "USD")),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = moneyOf(40_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = "Brand One"),
            brandToken2 to CartBrandFixture.create(token = brandToken2, name = "Brand Two"),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.BelowMinimum(brandToken1, isFaireSourceBrand = true, isFaireSourceRetailer = true),
            brandCartToken2 to CheckoutBlockedReason.BelowMinimum(brandToken2, isFaireSourceBrand = true, isFaireSourceRetailer = true),
        )

        // Set Faire Source minimum above the combined total (70)
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        var result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        with(result!!) {
            assertThat(message).isEqualTo(
                stringTranslator.get(
                    "cart.faire_source_brand_cart_preview.checkout_tooltip.below_minimum.message",
                ),
            )
            assertThat(ctaText).isNull()
            assertThat(ctaUrl).isNull()
        }

        // Set Faire Source minimum below the combined total (70)
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(50_00L, "USD"))
        result = producer.produces(
            brandCarts = brandCarts,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            currencyUnit = CurrencyUnit.USD,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `returns tooltip for first non-below-minimum blocking reason found`() {
        val brandName1 = "Needs Review Brand"
        val brandName2 = "On Vacation Brand"
        val vacationEndDate = clock.currentDateTime().plusDays(5)
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
            BrandCartFixture.create(token = brandCartToken2, brandToken = brandToken2),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(50_00L, "USD")),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = moneyOf(60_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName1),
            brandToken2 to CartBrandFixture.create(token = brandToken2, name = brandName2),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NeedsReview,
            brandCartToken2 to CheckoutBlockedReason.OnVacation(vacationEndDate),
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            currencyUnit = CurrencyUnit.USD,
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message).isNotEmpty()
        // Should return the first blocking reason (NeedsReview for brandName1)
        assertThat(result.ctaText).isNull()
        assertThat(result.ctaUrl).isNull()
    }

    @Test
    fun `returns tooltip when user does not have checkout permission`() {
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
            BrandCartFixture.create(token = brandCartToken2, brandToken = brandToken2),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
            brandToken2 to BrandStatsFixture.create(brandToken = brandToken2, itemTotal = moneyOf(50_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = "Brand One"),
            brandToken2 to CartBrandFixture.create(token = brandToken2, name = "Brand Two"),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NotApplicable,
            brandCartToken2 to CheckoutBlockedReason.NotApplicable,
        )

        // Set minimum below the total so cart would otherwise be valid
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = false,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_preview.checkout_tooltip.no_checkout_permission.message"))
        assertThat(result.ctaText).isNull()
        assertThat(result.ctaUrl).isNull()
    }

    @Test
    fun `returns permission tooltip before checking other blocking reasons`() {
        val brandName = "Test Brand"
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(100_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName),
        )
        // Even though the brand cart needs review, permission check should take priority
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NeedsReview,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = false,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = false,
        )

        assertThat(result).isNotNull()
        // Should return permission error, not the NeedsReview error
        assertThat(result!!.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_preview.checkout_tooltip.no_checkout_permission.message"))
        assertThat(result.ctaText).isNull()
        assertThat(result.ctaUrl).isNull()
    }

    @Test
    fun `returns Faire Source review tooltip when session cannot place order`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))
        val brandCarts = listOf(
            BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1),
        )
        val brandStats = mapOf(
            brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(150_00L, "USD")),
        )
        val cartBrands = mapOf(
            brandToken1 to CartBrandFixture.create(token = brandToken1, name = "Test Brand"),
        )
        val checkoutBlockedReasons = mapOf(
            brandCartToken1 to CheckoutBlockedReason.NeedsReview,
        )

        val result = producer.produces(
            brandCarts = brandCarts,
            currencyUnit = CurrencyUnit.USD,
            brandStats = brandStats,
            cartBrands = cartBrands,
            checkoutBlockedReasonByBrandCartToken = checkoutBlockedReasons,
            sessionCanPlaceOrder = false,
            reviewState = needsReviewState,
            isInDoubleDashWindow = false,
        )!!

        assertThat(result.message)
            .isEqualTo(stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.needs_review.message"))
    }

    @Test
    fun `ignores Faire Source review when session can place order`() {
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        assertThat(
            producer.produces(
                brandCarts = listOf(BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1)),
                currencyUnit = CurrencyUnit.USD,
                brandStats = mapOf(
                    brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(150_00L, "USD")),
                ),
                cartBrands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1, name = "Test Brand")),
                checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken1 to CheckoutBlockedReason.NotApplicable),
                sessionCanPlaceOrder = true,
                reviewState = needsReviewState,
                isInDoubleDashWindow = false,
            ),
        ).isNull()
    }

    @Test
    fun `returns brand blocker over Faire Source review when session can place order`() {
        val brandName = "Region Restricted Brand"
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        val result = producer.produces(
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1)),
            currencyUnit = CurrencyUnit.USD,
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(150_00L, "USD")),
            ),
            cartBrands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName)),
            checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken1 to CheckoutBlockedReason.RegionRestricted),
            sessionCanPlaceOrder = true,
            reviewState = needsReviewState,
            isInDoubleDashWindow = false,
        )!!

        assertThat(result.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.region_restriction.message", brandName))
    }

    @Test
    fun `waives only the Faire Source minimum in a Double Dash window`() {
        val brandName = "Region Restricted Brand"
        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_ORDER_MINIMUM_THRESHOLD, moneyOf(100_00L, "USD"))

        assertThat(produceInDoubleDashWindow(brandName, CheckoutBlockedReason.NotApplicable)).isNull()
        assertThat(produceInDoubleDashWindow(brandName, CheckoutBlockedReason.RegionRestricted)!!.message)
            .isEqualTo(stringTranslator.get("cart.faire_source_brand_cart_checkout.disclaimer.region_restriction.message", brandName))
    }

    private fun produceInDoubleDashWindow(brandName: String, checkoutBlockedReason: CheckoutBlockedReason): FaireSourceCheckoutTooltip? {
        return producer.produces(
            brandCarts = listOf(BrandCartFixture.create(token = brandCartToken1, brandToken = brandToken1)),
            currencyUnit = CurrencyUnit.USD,
            brandStats = mapOf(
                brandToken1 to BrandStatsFixture.create(brandToken = brandToken1, itemTotal = moneyOf(50_00L, "USD")),
            ),
            cartBrands = mapOf(brandToken1 to CartBrandFixture.create(token = brandToken1, name = brandName)),
            checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken1 to checkoutBlockedReason),
            sessionCanPlaceOrder = true,
            reviewState = holdbackReviewState,
            isInDoubleDashWindow = true,
        )
    }
}
