package com.faire.carts.v2

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoopNextOrActivePromotionalEventFetcher
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedShipmentItem
import com.faire.orders.CoreBrandDiscountNameModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource.MODEL_GENERATED
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingCostEstimate
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.FakeCoreVolumeBasedDiscountServiceDataLoader
import com.faire.relationship_statistics.RealCoreVolumeBasedDiscountService
import com.faire.retailers.free_shipping.NoopFaireDirectBenefitsFetcher
import com.faire.retailers.offers.CoreIncentiveCampaignMessageProviderModule
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveHistoryLoader
import com.faire.retailers.offers.first_order_incentive.NoopFirstOrderIncentiveHistoryLoader
import com.faire.retailers.signup_incentive_overlap.CoreFaireDirectRetailerWithFoiModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.faireFundedGuaranteedShipping.FakeFaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.FakeGuaranteedDtfEligibilityCheckerModule
import com.faire.taxes.CoreTaxNameProviderModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsBuilderV2ShipmentSubtotalTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestSettingsModule(),
            FakeCaffeineProviderModule(),
            FakeMysqlModule,
            FakeAudienceProfileLookupModule,
            NoopLocalizationModule(onlyBindLocaleKey = true),
            TestActionScopedCurrencyLocaleKeyModule(),
            ActionScopedRequestInformationModule,
            ActionScopedHttpServletRequestModule,
            TestStringTranslatorModule,
            TestMoneyChangerModule,
            CoreTaxNameProviderModule,
            CoreBrandDiscountNameModule,
            CoreIncentiveCampaignMessageProviderModule,
            CoreFaireDirectRetailerWithFoiModule,
            FakeGuaranteedDtfEligibilityCheckerModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<FaireDirectBenefitsFetcher>().toInstance(NoopFaireDirectBenefitsFetcher)
                    bind<FirstOrderIncentiveHistoryLoader>().toInstance(NoopFirstOrderIncentiveHistoryLoader)
                    bind<NextOrActivePromotionalEventFetcher>().toInstance(NoopNextOrActivePromotionalEventFetcher)
                    bind<CoreVolumeBasedDiscountService>().to<RealCoreVolumeBasedDiscountService>()
                    bind<CoreVolumeBasedDiscountService.DataLoader>().toInstance(FakeCoreVolumeBasedDiscountServiceDataLoader)
                    bind<FaireFundedGuaranteedShippingEligibilityChecker>()
                        .toInstance(FakeFaireFundedGuaranteedShippingEligibilityChecker())
                }
            },
        )
        .build()

    @Inject
    private lateinit var builder: CheckoutLineItemsBuilderV2

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var clock: TestClock

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = currency.code)
    private val minimumAmount = moneyOf(200_00L, currency)

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
        settingsMutator.writeSingleValue(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626, false)
    }

    @Test
    fun `places shipment subtotal lines before the brand item total`() {
        val lineItems = buildBrandLineItems()

        assertThat(lineItems.map { it.style }).startsWith(
            LineItemStyle.SHIPMENT_SUBTOTAL,
            LineItemStyle.SHIPMENT_SUBTOTAL,
            LineItemStyle.SUB_TOTAL,
        )
        assertThat(lineItems.take(2).map { it.name }).containsExactly("Shipment 1", "Shipment 2")
    }

    @Test
    fun `omits shipment subtotal lines on checkout summary`() {
        val lineItems = buildBrandLineItems(isCheckoutSummary = true)

        assertThat(lineItems.map { it.style }).doesNotContain(LineItemStyle.SHIPMENT_SUBTOTAL)
    }

    @Test
    fun `omits shipment subtotal lines on Faire Source carts`() {
        val lineItems = buildBrandLineItems(isFaireSourceCart = true)

        assertThat(lineItems.map { it.style }).doesNotContain(LineItemStyle.SHIPMENT_SUBTOTAL)
    }

    private fun buildBrandLineItems(
        isCheckoutSummary: Boolean = false,
        isFaireSourceCart: Boolean = false,
    ): List<OrderSummaryLineItem> {
        return builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder(),
            displayCurrency = currency,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            isCheckoutSummary = isCheckoutSummary,
            minimumAmountByBrandToken = mapOf(brandToken to moneyOf(0L, currency)),
            isFaireSourceCart = isFaireSourceCart,
            brandStatsByBrandToken = mapOf(brandToken to multiShipmentBrandStats()),
        )
    }

    private fun multiShipmentBrandStats(): BrandStats {
        val pricesByCartItem = mapOf(inStockItem() to 100_00L, preorderItem() to 50_00L)
        val itemTotal = moneyOf(pricesByCartItem.values.sum(), currency)
        val shipments = brandCartShipmentsCalculator.calculate(
            cartItems = pricesByCartItem.keys.toList(),
            itemPrices = pricesByCartItem.entries.associate { (cartItem, cents) ->
                cartItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                    originalTotalItemPrice = moneyOf(cents, currency),
                    discountedTotalItemPrice = moneyOf(cents, currency),
                )
            },
            minimumAmount = minimumAmount,
            currency = currency,
        )
        return BrandStatsTestFixture.create(
            brandToken = brandToken,
            minimumAmount = minimumAmount,
            availableToShipTotal = moneyOf(100_00L, currency),
            itemTotal = itemTotal,
            originalItemTotal = itemTotal,
            amountBelowMinimum = minimumAmount - itemTotal,
            brandState = BrandCartV2.State.BELOW_MINIMUM,
            shipments = shipments,
        )
    }

    private fun calculatedOrder(): CalculatedOrder {
        val brandOrder = CalculatedBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = "Brand",
            items = listOf(),
            retailerCurrency = currency,
            brandCurrency = currency,
            brandToRetailerExchangeRate = CurrencyConversionRate(
                fromCurrency = currency.code,
                toCurrency = currency.code,
                rate = 1.0,
            ),
            isPreorder = false,
            shippingWindow = null,
            freeDutiesReason = null,
            freeShippingReason = null,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, currency),
            shipments = listOf(
                CalculatedShipmentItem(
                    shipmentItemToken = null,
                    retailerCost = moneyOf(0L, currency),
                    estimationSource = MODEL_GENERATED,
                ),
            ),
        )
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = mapOf(
                brandToken to CalculatedBrandOrdersGroup(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandToken = brandToken,
                    brandName = "Brand",
                    brandOrders = listOf(brandOrder),
                    appliedBrandPromos = listOf(),
                    rawShippingEstimates = mapOf(
                        null to ShippingCostEstimate(
                            expectedCost = moneyOf(0L, currency),
                            source = MODEL_GENERATED,
                        ),
                    ),
                    freeDutiesReason = null,
                ),
            ),
        )
    }

    private fun inStockItem(): CartItem {
        return CartItem(
            token = Token.generate<CART_ITEM>().id,
            brandToken = brandToken.id,
            quantity = 1,
        )
    }

    private fun preorderItem(): CartItem {
        return CartItem(
            token = Token.generate<CART_ITEM>().id,
            brandToken = brandToken.id,
            quantity = 1,
            preordered = true,
            expectedShipDate = clock.currentDateTime().plusDays(30).millis,
            expectedShipWindowDays = 14,
        )
    }
}
