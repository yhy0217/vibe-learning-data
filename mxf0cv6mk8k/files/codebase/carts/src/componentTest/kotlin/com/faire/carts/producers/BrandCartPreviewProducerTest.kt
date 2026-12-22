package com.faire.carts.producers

import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.carts.BrandCartV2Fixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartsDateFormatterModule
import com.faire.carts.CartsLocalizationModule
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.inject.typeLiteral
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.time.TestClock
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.BrandCartPreview
import com.faire.proto.carts.BrandCartPromoStatusEnum
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.READY_FOR_CHECKOUT
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.Image
import com.faire.proto.data.InformationMessage
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.FulfilledByFaireSetting.FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710
import com.faire.settings.SettingsMutator
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScopedProviderModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.Optional

private const val FEATURED_SHIPMENT_IDENTIFIER = "shipment_1"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartPreviewProducerTest {
    private val requestInformation = mockk<RequestInformation>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestClockModule())
            install(DefaultSettingsModule())
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(CartsLocalizationModule)
            install(FakeAmazonDynamoDbModule())
            install(FakeCaffeineProviderModule())
            install(FaireExecutorsModule())
            install(FakeMysqlModule)
            install(NoOpMetricsModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(CartsDateFormatterModule)
            install(TestActionScopedCurrencyLocaleKeyModule())
            install(object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindConstant(
                        typeLiteral<Optional<RequestInformation>>(),
                        Optional.of(requestInformation),
                    )
                }
            })
        }
    }

    @Inject
    private lateinit var producer: BrandCartPreviewProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @Test
    fun `producer shows faire source badge when brand cart has fbf benefits and retailer is in experiment`() {
        val brandCart = BrandCartV2Fixture.create(
            token = brandCartToken,
            brandToken = brandToken,
            fulfilledByFaireBenefitsType = FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )

        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = true,
        )

        with(result.single()) {
            assertThat(faireSourceBadge!!.text).isEqualTo("Faire Source")
            assertThat(faireSourceBadge!!.textColor).isEqualTo("#735B21")
            assertThat(faireSourceBadge!!.backgroundColor).isEqualTo("#F6F2E8")
            assertThat(fbfBenefitsType).isEqualTo(FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
        }
    }

    @Test
    fun `producer does not show faire source badge when retailer is not in experiment`() {
        val brandCart = BrandCartV2Fixture.create(
            token = brandCartToken,
            brandToken = brandToken,
            fulfilledByFaireBenefitsType = FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().faireSourceBadge).isNull()
    }

    @Test
    fun `producer does not show faire source badge when brand cart has no fbf benefits`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().faireSourceBadge).isNull()
    }

    @Test
    fun `producer handles different original totals vs item totals`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val itemTotal = moneyOf(80_00L, "USD")
        val originalItemTotal = moneyOf(100_00L, "USD")
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = itemTotal,
            originalItemTotal = originalItemTotal,
        )
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        with(result.single()) {
            assertThat(total).isEqualTo(itemTotal)
            assertThat(totalBeforeDiscounts).isEqualTo(originalItemTotal)
        }
    }

    @Test
    fun `producer does not show totalBeforeDiscounts when same as total`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val itemTotal = moneyOf(80_00L, "USD")
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = itemTotal,
            originalItemTotal = itemTotal, // Same as item total
        )
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        with(result.single()) {
            assertThat(total).isEqualTo(itemTotal)
            assertThat(totalBeforeDiscounts).isNull()
        }
    }

    @Test
    fun `producer limits cart item images to 5`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)

        val cartItems = List(7) { index ->
            createCartItemV2(
                brandToken = brandToken,
                image = createTestImage("https://example.com/item$index.jpg"),
            )
        }

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = cartItems,
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        with(result.single()) {
            assertThat(cartItemCount).isEqualTo(7L)
            assertThat(cartItemImages.map { it.url }).containsExactlyInAnyOrder(
                "https://example.com/item0.jpg",
                "https://example.com/item1.jpg",
                "https://example.com/item2.jpg",
                "https://example.com/item3.jpg",
                "https://example.com/item4.jpg",
            )
        }
    }

    @Test
    fun `producer handles blocked checkout`() {
        val brandToken2 = Token.generate<BRAND>()
        val brandCartToken2 = Token.generate<BRAND_CART>()

        val brandToken3 = Token.generate<BRAND>()
        val brandCartToken3 = Token.generate<BRAND_CART>()

        val itemTotal = moneyOf(80_00L, "USD")

        val brandCartTokenByBrandToken = mapOf(
            brandToken to brandCartToken,
            brandToken2 to brandCartToken2,
            brandToken3 to brandCartToken3,
        )

        val brandByBrandToken = brandCartTokenByBrandToken.keys.associateWith { CartBrandFixture.create(token = it) }
        val brandCartByBrandToken = brandCartTokenByBrandToken.mapValues { (brandToken, brandCartToken) ->
            BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        }
        val brandStatsByBrandToken = brandCartTokenByBrandToken.keys.associateWith { brandToken ->
            BrandStatsFixture.create(
                brandToken = brandToken,
                brandState = READY_FOR_CHECKOUT,
                itemTotal = itemTotal,
                originalItemTotal = itemTotal,
            )
        }
        val cartItems = brandCartTokenByBrandToken.keys.map { createCartItemV2(brandToken = it) }

        val result = producer.produces(
            brandCarts = brandCartByBrandToken.values.toList(),
            cartBrands = brandByBrandToken,
            brandStatsByBrandToken = brandStatsByBrandToken,
            minimumFieldsByBrandToken = minimumFields(*brandStatsByBrandToken.values.toTypedArray()),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(*brandStatsByBrandToken.values.toTypedArray()),
            cartItemsV2 = cartItems,
            checkoutTooltipByBrandCartToken = mapOf(
                brandCartToken to BrandCartPreview.Tooltip(message = "Needs review"),
            ),
            checkoutBlockedReasonByBrandCartToken = mapOf(
                brandCartToken to BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview,
                brandCartToken2 to BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
                // brandCartToken3 missing
            ),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        with(result.first { it.brandToken == brandToken.id }) {
            assertThat(disableCheckoutButton).isTrue()
            assertThat(checkoutTooltip!!.message).isEqualTo("Needs review")
        }
        with(result.first { it.brandToken == brandToken2.id }) {
            assertThat(disableCheckoutButton).isFalse()
            assertThat(checkoutTooltip).isNull()
        }
        with(result.first { it.brandToken == brandToken3.id }) {
            assertThat(disableCheckoutButton).isFalse()
            assertThat(checkoutTooltip).isNull()
        }
    }

    @Test
    fun `producer includes insider label if progress cart redesign labels are enabled`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(
                brandToken to InsiderMessagingData(
                    belowCheckInsiderInformationMessage = InformationMessage(label = "Test message"),
                    generalInsiderInformationMessages = listOf(),
                    statusBadge = null,
                    insiderBenefits = null,
                ),
            ),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().insiderLabel?.text).isEqualTo("Test message")
    }

    @Test
    fun `producer does not include insider label if cart redesign is enabled and the new labels are not`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        settingsMutator.writeSingleValue(FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710, false)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(
                brandToken to InsiderMessagingData(
                    belowCheckInsiderInformationMessage = InformationMessage(text = "Test message"),
                    generalInsiderInformationMessages = listOf(),
                    statusBadge = null,
                    insiderBenefits = null,
                ),
            ),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().insiderLabel).isNull()
    }

    @Test
    fun `producer returns savedForLater property correctly`() {
        val brandCartSavedForLater = BrandCartV2Fixture.create(
            token = brandCartToken,
            brandToken = brandToken,
            savedForLater = true,
        )
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCartSavedForLater),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().savedForLater).isTrue()
    }

    @Test
    fun `producer includes brandPromotionDescription when promo text is available`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(brandToken to "Up to 15% off"),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().brandPromotionDescription).isEqualTo("Up to 15% off")
    }

    @Test
    fun `producer omits brandPromotionDescription when no promo exists`() {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)
        val cartItem = createCartItemV2(brandToken = brandToken)

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(cartItem),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result.single().brandPromotionDescription).isNull()
    }

    @ParameterizedTest
    @MethodSource("prefixedPromoStatusCases")
    fun `producer prefixes brandPromotionDescription with the status when ending soon or new`(
        status: CartPromoStatus,
        expectedDescription: String,
    ) {
        val preview = producePromoPreview(status, promoDescription = "Up to 15% off")

        assertThat(preview.brandPromotionDescription).isEqualTo(expectedDescription)
    }

    @Test
    fun `producer leaves brandPromotionDescription unchanged when promo status is none`() {
        val preview = producePromoPreview(CartPromoStatus(PromoStatus.NONE), promoDescription = "Up to 15% off")

        assertThat(preview.brandPromotionDescription).isEqualTo("Up to 15% off")
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.NONE)
    }

    @Test
    fun `producer leaves brandPromotionDescription unchanged and sets REGULAR promoStatus for regular promo`() {
        val preview = producePromoPreview(CartPromoStatus(PromoStatus.REGULAR), promoDescription = "Up to 15% off")

        assertThat(preview.brandPromotionDescription).isEqualTo("Up to 15% off")
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.REGULAR)
    }

    @Test
    fun `producer populates promoStatus without prefixing description when experiment is disabled`() {
        val preview = producePromoPreview(
            status = CartPromoStatus(PromoStatus.ENDING_SOON, daysLeft = 2),
            promoDescription = "Up to 15% off",
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(preview.brandPromotionDescription).isEqualTo("Up to 15% off")
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.ENDING_SOON)
    }

    @Test
    fun `producer leaves brandPromotionDescription null when no promo description exists`() {
        val preview = producePromoPreview(CartPromoStatus(PromoStatus.NEW), promoDescription = null)

        assertThat(preview.brandPromotionDescription).isNull()
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.NEW)
    }

    @Test
    fun `producer leaves brandPromotionDescription null when promo description is blank`() {
        val preview = producePromoPreview(CartPromoStatus(PromoStatus.NEW), promoDescription = "   ")

        assertThat(preview.brandPromotionDescription).isNull()
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.NEW)
    }

    @Test
    fun `producer leaves brandPromotionDescription unchanged when promo status is absent`() {
        val preview = producePromoPreview(status = null, promoDescription = "Up to 15% off")

        assertThat(preview.brandPromotionDescription).isEqualTo("Up to 15% off")
        assertThat(preview.promoStatus).isEqualTo(BrandCartPromoStatusEnum.PromoStatus.NONE)
    }

    @Test
    fun `featured shipment fields come from minimum fields and shipment groups`() {
        val preview = produceShipmentPreview(
            minimumFields = BrandCartMinimumFields(
                total = moneyOf(250_00L, "USD"),
                amountBelowMinimum = moneyOf(-50_00L, "USD"),
                featuredSubtotal = moneyOf(150_00L, "USD"),
                featuredShipmentGroupIdentifier = FEATURED_SHIPMENT_IDENTIFIER,
                featuredShipment = null,
            ),
            featuredLabel = "Shipment 1 of 2",
            itemCount = 2,
            checkoutBlockedReason = BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
        )

        with(preview) {
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(0L, "USD"))
            assertThat(featuredShipmentLabel).isEqualTo("Shipment 1 of 2")
            assertThat(disableCheckoutButton).isFalse()
            assertThat(cartItemCount).isEqualTo(2L)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, "USD"))
        }
    }

    @Test
    fun `opted-in and opted-out brands keep shipment fields only for the opted-in brand`() {
        val optedInBrandToken = brandToken
        val optedOutBrandToken = Token.generate<BRAND>()
        val optedInBrandCartToken = brandCartToken
        val optedOutBrandCartToken = Token.generate<BRAND_CART>()
        val optedInBrandCart = BrandCartV2Fixture.create(token = optedInBrandCartToken, brandToken = optedInBrandToken)
        val optedOutBrandCart = BrandCartV2Fixture.create(token = optedOutBrandCartToken, brandToken = optedOutBrandToken)
        val optedInStats = BrandStatsFixture.create(
            brandToken = optedInBrandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = moneyOf(400_00L, "USD"),
            amountBelowMinimum = moneyOf(-150_00L, "USD"),
            minimumAmount = moneyOf(200_00L, "USD"),
        )
        val optedOutStats = BrandStatsFixture.create(
            brandToken = optedOutBrandToken,
            brandState = READY_FOR_CHECKOUT,
            itemTotal = moneyOf(180_00L, "USD"),
            amountBelowMinimum = moneyOf(20_00L, "USD"),
            minimumAmount = moneyOf(200_00L, "USD"),
        )
        val optedInMinimumFields = BrandCartMinimumFields(
            total = moneyOf(250_00L, "USD"),
            amountBelowMinimum = moneyOf(50_00L, "USD"),
            featuredSubtotal = moneyOf(250_00L, "USD"),
            featuredShipmentGroupIdentifier = FEATURED_SHIPMENT_IDENTIFIER,
            featuredShipment = null,
        )

        val result = producer.produces(
            brandCarts = listOf(optedInBrandCart, optedOutBrandCart),
            cartBrands = mapOf(
                optedInBrandToken to CartBrandFixture.create(token = optedInBrandToken),
                optedOutBrandToken to CartBrandFixture.create(token = optedOutBrandToken),
            ),
            brandStatsByBrandToken = mapOf(optedInBrandToken to optedInStats, optedOutBrandToken to optedOutStats),
            minimumFieldsByBrandToken = mapOf(
                optedInBrandToken to optedInMinimumFields,
            ) + minimumFields(optedOutStats),
            shipmentGroupsByBrandToken = mapOf(
                optedInBrandToken to listOf(
                    ShipmentGroup(
                        identifier = FEATURED_SHIPMENT_IDENTIFIER,
                        orderLabelFormatted = "Shipment 1 of 2",
                    ),
                ),
            ),
            discountedTotalsByBrand = mapOf(
                optedInBrandToken to BrandCartPreviewDiscountedTotals(
                    itemTotal = moneyOf(250_00L, "USD"),
                    originalItemTotal = moneyOf(250_00L, "USD"),
                    totalAfterAllBrandPromos = moneyOf(250_00L, "USD"),
                ),
            ) + discountedTotals(optedOutStats),
            cartItemsV2 = listOf(
                createCartItemV2(brandToken = optedInBrandToken),
                createCartItemV2(brandToken = optedOutBrandToken),
            ),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(
                optedInBrandCartToken to BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
                optedOutBrandCartToken to BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
            ),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        )

        assertThat(result).hasSize(2)
        with(result.single { it.brandToken == optedInBrandToken.id }) {
            assertThat(featuredShipmentLabel).isEqualTo("Shipment 1 of 2")
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(50_00L, "USD"))
            assertThat(total).isEqualTo(moneyOf(250_00L, "USD"))
        }
        with(result.single { it.brandToken == optedOutBrandToken.id }) {
            assertThat(featuredShipmentLabel).isNull()
            assertThat(amountBelowMinimum).isEqualTo(moneyOf(20_00L, "USD"))
            assertThat(total).isEqualTo(moneyOf(180_00L, "USD"))
        }
    }

    @Test
    fun `featured shipment label is dropped when every shipment is above minimum`() {
        val preview = produceShipmentPreview(
            minimumFields = BrandCartMinimumFields(
                total = moneyOf(550_00L, "USD"),
                amountBelowMinimum = moneyOf(-350_00L, "USD"),
                featuredSubtotal = moneyOf(250_00L, "USD"),
                featuredShipmentGroupIdentifier = FEATURED_SHIPMENT_IDENTIFIER,
                featuredShipment = null,
            ),
            featuredLabel = "Shipment 1 of 2",
            itemCount = 2,
            checkoutBlockedReason = BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
            shipments = shipments(inStockSubtotal = 250_00L, preorderSubtotal = 300_00L),
        )

        assertThat(preview.featuredShipmentLabel).isNull()
    }

    @Test
    fun `featured shipment label is kept when a shipment is below minimum`() {
        val preview = produceShipmentPreview(
            minimumFields = BrandCartMinimumFields(
                total = moneyOf(400_00L, "USD"),
                amountBelowMinimum = moneyOf(-200_00L, "USD"),
                featuredSubtotal = moneyOf(250_00L, "USD"),
                featuredShipmentGroupIdentifier = FEATURED_SHIPMENT_IDENTIFIER,
                featuredShipment = null,
            ),
            featuredLabel = "Shipment 1 of 2",
            itemCount = 2,
            checkoutBlockedReason = BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable,
            shipments = shipments(inStockSubtotal = 250_00L, preorderSubtotal = 150_00L),
        )

        assertThat(preview.featuredShipmentLabel).isEqualTo("Shipment 1 of 2")
    }

    private fun shipments(inStockSubtotal: Long, preorderSubtotal: Long): BrandCartShipments {
        val inStockItem = CartItemFixture.create()
        val preorderItem = CartItemFixture.create(
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        )
        return brandCartShipmentsCalculator.calculate(
            cartItems = listOf(inStockItem, preorderItem),
            itemPrices = mapOf(
                inStockItem.token!!.toToken<CART_ITEM>() to priceInfo(inStockSubtotal),
                preorderItem.token!!.toToken<CART_ITEM>() to priceInfo(preorderSubtotal),
            ),
            minimumAmount = moneyOf(200_00L, USD),
            currency = USD,
        )
    }

    private fun priceInfo(subtotal: Long): CartItemPriceInfo {
        return CartItemPriceInfo(
            originalTotalItemPrice = moneyOf(subtotal, USD),
            discountedTotalItemPrice = moneyOf(subtotal, USD),
        )
    }

    private fun producePromoPreview(
        status: CartPromoStatus?,
        promoDescription: String?,
        isOnSaleCartPrioritizationEnabled: Boolean = true,
    ): BrandCartPreview {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandState = READY_FOR_CHECKOUT)

        return producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = minimumFields(brandStats),
            shipmentGroupsByBrandToken = mapOf(),
            discountedTotalsByBrand = discountedTotals(brandStats),
            cartItemsV2 = listOf(createCartItemV2(brandToken = brandToken)),
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = promoDescription?.let { mapOf(brandToken to it) } ?: mapOf(),
            promoStatusByBrandToken = status?.let { mapOf(brandToken to it) } ?: mapOf(),
            isOnSaleCartPrioritizationEnabled = isOnSaleCartPrioritizationEnabled,
            isFaireSourceEligibleRetailer = false,
        ).single()
    }

    private fun produceShipmentPreview(
        minimumFields: BrandCartMinimumFields,
        featuredLabel: String,
        itemCount: Int,
        checkoutBlockedReason: BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason,
        brandState: BrandCartV2.State = READY_FOR_CHECKOUT,
        itemTotal: FaireMoney = minimumFields.total,
        shipments: BrandCartShipments? = null,
    ): BrandCartPreview {
        val brandCart = BrandCartV2Fixture.create(token = brandCartToken, brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken)
        val brandStats = BrandStatsFixture.create(
            brandToken = brandToken,
            brandState = brandState,
            itemTotal = itemTotal,
            originalItemTotal = itemTotal,
            amountBelowMinimum = minimumFields.amountBelowMinimum,
            minimumAmount = moneyOf(200_00L, "USD"),
            shipments = shipments,
        )
        val shipmentGroups = mapOf(
            brandToken to listOf(
                ShipmentGroup(
                    identifier = FEATURED_SHIPMENT_IDENTIFIER,
                    orderLabelFormatted = featuredLabel,
                ),
            ),
        )

        return producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            brandStatsByBrandToken = mapOf(brandToken to brandStats),
            minimumFieldsByBrandToken = mapOf(brandToken to minimumFields),
            shipmentGroupsByBrandToken = shipmentGroups,
            discountedTotalsByBrand = mapOf(
                brandToken to BrandCartPreviewDiscountedTotals(
                    itemTotal = minimumFields.total,
                    originalItemTotal = minimumFields.total,
                    totalAfterAllBrandPromos = minimumFields.total,
                ),
            ),
            cartItemsV2 = List(itemCount) { createCartItemV2(brandToken = brandToken) },
            checkoutTooltipByBrandCartToken = mapOf(),
            checkoutBlockedReasonByBrandCartToken = mapOf(brandCartToken to checkoutBlockedReason),
            insiderMessagingByBrand = mapOf(),
            promoDescriptionsByBrandToken = mapOf(),
            promoStatusByBrandToken = mapOf(),
            isOnSaleCartPrioritizationEnabled = false,
            isFaireSourceEligibleRetailer = false,
        ).single()
    }

    private fun minimumFields(
        vararg brandStats: BrandStats,
    ): Map<Token<BRAND>, BrandCartMinimumFields> {
        return brandStats.associate { stats ->
            stats.brandToken to BrandCartMinimumFields(
                total = stats.itemTotal,
                amountBelowMinimum = stats.amountBelowMinimum,
                featuredSubtotal = stats.itemTotal,
                featuredShipmentGroupIdentifier = null,
                featuredShipment = null,
            )
        }
    }

    private fun discountedTotals(
        vararg brandStats: BrandStats,
    ): Map<Token<BRAND>, BrandCartPreviewDiscountedTotals> {
        return brandStats.associate { stats ->
            stats.brandToken to BrandCartPreviewDiscountedTotals(
                itemTotal = stats.itemTotal,
                originalItemTotal = stats.originalItemTotal,
                totalAfterAllBrandPromos = stats.itemTotal,
            )
        }
    }

    private fun createCartItemV2(
        brandToken: Token<BRAND>,
        image: Image? = null,
    ): CartItemV2 {
        return CartItemV2(
            brandToken = brandToken.id,
            quantity = 1L,
            image = image,
        )
    }

    private fun createTestImage(url: String): Image {
        return Image(
            token = Token.generate<IMAGE>().id,
            url = url,
            width = 100,
            height = 100,
            type = null,
            tags = listOf(),
            sequence = null,
            altText = null,
        )
    }

    companion object {
        @JvmStatic
        fun prefixedPromoStatusCases(): List<Arguments> {
            return listOf(
                Arguments.of(CartPromoStatus(PromoStatus.ENDING_SOON, daysLeft = 2), "2 days left \u00B7 Up to 15% off"),
                Arguments.of(CartPromoStatus(PromoStatus.ENDING_SOON, daysLeft = 0), "Ends today \u00B7 Up to 15% off"),
                Arguments.of(CartPromoStatus(PromoStatus.NEW), "New \u00B7 Up to 15% off"),
            )
        }
    }
}
