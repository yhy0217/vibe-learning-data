package com.faire.carts.v2

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NoopNextOrActivePromotionalEventFetcher
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderItem
import com.faire.orders.CalculatedShipmentItem
import com.faire.orders.CoreBrandDiscountNameModule
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.Address
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.EstimatedShippingCostSource.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.EstimatedShippingCostSource.MODEL_GENERATED
import com.faire.proto.data.EstimatedShippingCostSource.UPM_FAIRE_FUNDED_GUARANTEED_SHIPPING
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderItem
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

private val faireFundedGuaranteedShippingEligibilityChecker = FakeFaireFundedGuaranteedShippingEligibilityChecker()

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutLineItemsBuilderV2UpfunnelAndFbfTest {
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
                        .toInstance(faireFundedGuaranteedShippingEligibilityChecker)
                }
            },
        )
        .build()

    @Inject
    private lateinit var builder: CheckoutLineItemsBuilderV2

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(
        token = retailerToken.id,
        currency = CurrencyUnit.USD.code,
        address = Address(postalCode = "94103"),
    )
    private val belowBrandMinimum = mapOf(brandToken to moneyOf(90_00L, CurrencyUnit.USD))

    @Before
    fun setUp() {
        sessionDataProvider.setRetailerUser(retailerToken)
        settingsMutator.writeSingleValue(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626, false)
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, false)
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = false
            onGuaranteed = false
            onFlatRate = false
        }
    }

    @Test
    fun `buildGeneralLineItems shows TBD estimated shipping when no shipping cost is available`() {
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(brandToken = brandToken, freeShippingReason = null, shippingCost = null),
        )

        val lineItems = buildGeneralLineItems(calculatedOrder)

        with(lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Est. shipping")
            assertThat(value_).isEqualTo("TBD")
            assertThat(valueMoney).isNull()
        }
    }

    @Test
    fun `buildGeneralLineItems shows TBD estimated shipping below brand minimum when not side cart`() {
        val lineItems = buildGeneralLineItems(
            calculatedOrder = belowMinimumCalculatedOrder(freeShippingReason = null),
            isBrandCartSummary = true,
            minimumAmountByBrandToken = belowBrandMinimum,
        )

        with(lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Est. shipping")
            assertThat(value_).isEqualTo("TBD")
            assertThat(valueMoney).isNull()
        }
    }

    @Test
    fun `buildBrandLineItems keeps Insider free shipping on brand cart summary below brand minimum`() {
        val lineItems = buildBrandLineItems(
            calculatedOrder = belowMinimumCalculatedOrder(freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP),
            isBrandCartSummary = true,
            minimumAmountByBrandToken = belowBrandMinimum,
        )

        with(lineItems.single { it.style == LineItemStyle.INSIDER_BENEFIT }) {
            assertThat(name).isEqualTo("Shipping with Insider")
            assertThat(value_).isEqualTo("Free")
        }
        assertThat(lineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `side cart below brand minimum omits estimated shipping`() {
        val calculatedOrder = belowMinimumCalculatedOrder(freeShippingReason = null)

        val generalLineItems = buildGeneralLineItems(
            calculatedOrder = calculatedOrder,
            isBrandCartSummary = true,
            isSideCart = true,
            isCartPage = false,
            minimumAmountByBrandToken = belowBrandMinimum,
        )

        assertThat(generalLineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `buildGeneralLineItems shows a brand free shipping threshold row when the guaranteed threshold is met`() {
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = brandToken,
                freeShippingReason = GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD,
                shippingCost = moneyOf(0L, CurrencyUnit.USD),
                estimationSource = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            ),
        )

        val lineItems = buildGeneralLineItems(calculatedOrder = calculatedOrder, isBrandCartSummary = true)

        with(lineItems.single { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }) {
            assertThat(name).isEqualTo("Shipping")
            assertThat(value_).isEqualTo("Free")
            assertThat(tooltipText).isNotNull()
        }
        assertThat(lineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `hides brand promo free shipping line and shows FST row when guaranteed threshold reason applies`() {
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = brandToken,
                freeShippingReason = GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD,
                shippingCost = moneyOf(0L, CurrencyUnit.USD),
                estimationSource = GUARANTEED_FREE_SHIPPING_THRESHOLD,
                appliedBrandPromos = listOf(
                    BrandPromo(code = "FREE SHIPPING PROMO", brandToken = brandToken.id, freeShipping = true),
                ),
            ),
        )

        val brandLineItems = buildBrandLineItems(calculatedOrder, isBrandCartSummary = true)
        val generalLineItems = buildGeneralLineItems(calculatedOrder, isBrandCartSummary = true)

        assertThat(brandLineItems).noneMatch { it.name == "FREE SHIPPING PROMO" }
        assertThat(brandLineItems).noneMatch { it.value_ == "Free Shipping" }
        with(generalLineItems.single { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }) {
            assertThat(name).isEqualTo("Shipping")
            assertThat(value_).isEqualTo("Free")
        }
        assertThat(generalLineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `shows brand promo free shipping line and no FST row when promo applies below the guaranteed threshold`() {
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = brandToken,
                freeShippingReason = null,
                shippingCost = moneyOf(15_00L, CurrencyUnit.USD),
                appliedBrandPromos = listOf(
                    BrandPromo(code = "FREE SHIPPING PROMO", brandToken = brandToken.id, freeShipping = true),
                ),
            ),
        )

        val brandLineItems = buildBrandLineItems(calculatedOrder, isBrandCartSummary = true)
        val generalLineItems = buildGeneralLineItems(calculatedOrder, isBrandCartSummary = true)

        with(brandLineItems.single { it.name == "FREE SHIPPING PROMO" }) {
            assertThat(style).isEqualTo(LineItemStyle.BRAND_PROMO)
            assertThat(value_).isEqualTo("Free Shipping")
        }
        assertThat(generalLineItems).noneMatch { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }
        assertThat(generalLineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `shows flat brand promo line alongside FST row when guaranteed threshold is met`() {
        val flatPromo = BrandPromo(
            code = "FLAT PROMO",
            brandToken = brandToken.id,
            freeShipping = false,
        )
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = brandToken,
                freeShippingReason = GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD,
                shippingCost = moneyOf(0L, CurrencyUnit.USD),
                estimationSource = GUARANTEED_FREE_SHIPPING_THRESHOLD,
                appliedBrandPromos = listOf(flatPromo),
                evaluatedOrderLevelDiscounts = listOf(
                    EvaluatedBrandDiscount(
                        token = null,
                        type = BrandDiscount.Type.BRAND_PROMO,
                        retailerAmount = moneyOf(5_00L, CurrencyUnit.USD),
                        freeShipping = false,
                        isBrandFunded = false,
                        brandDiscount = BrandDiscount(
                            type = BrandDiscount.Type.BRAND_PROMO,
                            brandToken = brandToken.id,
                            appliedBrandPromo = flatPromo,
                        ),
                    ),
                ),
            ),
        )

        val brandLineItems = buildBrandLineItems(calculatedOrder, isBrandCartSummary = true)
        val generalLineItems = buildGeneralLineItems(calculatedOrder, isBrandCartSummary = true)

        with(brandLineItems.single { it.style == LineItemStyle.BRAND_PROMO }) {
            assertThat(valueMoney).isEqualTo(moneyOf(-5_00L, CurrencyUnit.USD))
        }
        assertThat(brandLineItems).noneMatch { it.value_ == "Free Shipping" }
        with(generalLineItems.single { it.style == LineItemStyle.BRAND_FREE_SHIPPING_THRESHOLD }) {
            assertThat(name).isEqualTo("Shipping")
            assertThat(value_).isEqualTo("Free")
        }
    }

    @Test
    fun `buildGeneralLineItems shows a free Insider shipping row when every brand is Insider eligible`() {
        val calculatedOrder = calculatedOrder(
            listOf(brandToken, Token.generate<BRAND>()).map { token ->
                brandOrdersGroup(
                    brandToken = token,
                    freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
                    shippingCost = moneyOf(0L, CurrencyUnit.USD),
                )
            },
        )

        val lineItems = buildGeneralLineItems(calculatedOrder)

        with(lineItems.single { it.style == LineItemStyle.INSIDER_BENEFIT }) {
            assertThat(name).isEqualTo("Shipping with Insider")
            assertThat(value_).isEqualTo("Free")
            assertThat(brandToken).isNull()
        }
        assertThat(lineItems).noneMatch { it.style == LineItemStyle.SHIPPING_ESTIMATE }
    }

    @Test
    fun `buildGeneralLineItems keeps estimated shipping when only some brands are Insider eligible`() {
        val insiderBrandToken = Token.generate<BRAND>()
        val shippingCost = moneyOf(15_00L, CurrencyUnit.USD)
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = insiderBrandToken,
                freeShippingReason = INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
                shippingCost = moneyOf(0L, CurrencyUnit.USD),
            ),
            brandOrdersGroup(
                brandToken = Token.generate<BRAND>(),
                freeShippingReason = null,
                shippingCost = shippingCost,
            ),
        )

        val generalLineItems = buildGeneralLineItems(calculatedOrder)
        val brandLineItems = buildBrandLineItems(calculatedOrder)

        assertThat(generalLineItems).noneMatch { it.style == LineItemStyle.INSIDER_BENEFIT }
        with(generalLineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Est. shipping")
            assertThat(valueMoney).isEqualTo(shippingCost)
        }
        with(brandLineItems.single { it.style == LineItemStyle.INSIDER_BENEFIT }) {
            assertThat(brandToken).isEqualTo(insiderBrandToken.id)
            assertThat(value_).isEqualTo("Free")
        }
    }

    @Test
    fun `buildGeneralLineItems uses Faire-funded shipping copy on the cart page for guaranteed FBF retailers`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onGuaranteed = true
        }
        val shippingCost = moneyOf(15_00L, CurrencyUnit.USD)

        val lineItems = buildGeneralLineItems(estimatedShippingCalculatedOrder(shippingCost))

        assertFaireFundedCartCopy(lineItems, shippingCost)
    }

    @Test
    fun `buildGeneralLineItems uses Faire-funded shipping copy on the cart page for flat rate FBF retailers`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onFlatRate = true
        }
        val shippingCost = moneyOf(15_00L, CurrencyUnit.USD)

        val lineItems = buildGeneralLineItems(estimatedShippingCalculatedOrder(shippingCost))

        assertFaireFundedCartCopy(lineItems, shippingCost)
    }

    @Test
    fun `buildGeneralLineItems uses estimated shipping copy when not on the cart page for FBF retailers`() {
        faireFundedGuaranteedShippingEligibilityChecker.apply {
            isEligible = true
            onGuaranteed = true
        }

        val lineItems = buildGeneralLineItems(
            calculatedOrder = estimatedShippingCalculatedOrder(moneyOf(15_00L, CurrencyUnit.USD)),
            isCartPage = false,
        )

        with(lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Est. shipping")
            assertThat(tooltipText).isEqualTo(
                "Shipping is estimated and may change when a brand fulfills the order.",
            )
        }
    }

    @Test
    fun `buildGeneralLineItems adds the Faire-funded guaranteed popover when every brand ships FBF guaranteed`() {
        val calculatedOrder = calculatedOrder(
            brandOrdersGroup(
                brandToken = brandToken,
                freeShippingReason = null,
                shippingCost = moneyOf(15_00L, CurrencyUnit.USD),
                estimationSource = UPM_FAIRE_FUNDED_GUARANTEED_SHIPPING,
            ),
        )

        val lineItems = buildGeneralLineItems(calculatedOrder)

        with(lineItems.single { it.popoverMessage != null }.popoverMessage!!) {
            assertThat(message).isEqualTo("The shipping price for this order is fixed.")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(ctaUrl).contains("/support/articles/49718512226203")
        }
    }

    private fun assertFaireFundedCartCopy(lineItems: List<OrderSummaryLineItem>, shippingCost: FaireMoney) {
        with(lineItems.single { it.style == LineItemStyle.SHIPPING_ESTIMATE }) {
            assertThat(name).isEqualTo("Shipping")
            assertThat(valueMoney).isEqualTo(shippingCost)
            assertThat(tooltipText).isNull()
        }
    }

    private fun buildGeneralLineItems(
        calculatedOrder: CalculatedOrder,
        isBrandCartSummary: Boolean = false,
        isSideCart: Boolean = false,
        isCartPage: Boolean = true,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney> = calculatedOrder.zeroBrandMinimums(),
    ): List<OrderSummaryLineItem> {
        return builder.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = CurrencyUnit.USD,
            calculatedOrder = calculatedOrder,
            addSubTotalLineItem = false,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = isBrandCartSummary,
            isSideCart = isSideCart,
            isCartPage = isCartPage,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
            totalBrokerageFees = moneyOf(0L, CurrencyUnit.USD),
            destinationCountry = null,
            isDutiesTaxesFeesLoading = false,
            isFaireSourceCart = false,
        )
    }

    private fun buildBrandLineItems(
        calculatedOrder: CalculatedOrder,
        isBrandCartSummary: Boolean = false,
        minimumAmountByBrandToken: Map<Token<BRAND>, FaireMoney> = calculatedOrder.zeroBrandMinimums(),
    ): List<OrderSummaryLineItem> {
        return builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = isBrandCartSummary,
            minimumAmountByBrandToken = minimumAmountByBrandToken,
        )
    }

    private fun CalculatedOrder.zeroBrandMinimums(): Map<Token<BRAND>, FaireMoney> {
        return brandOrdersGroups.keys.associateWith { moneyOf(0L, CurrencyUnit.USD) }
    }

    private fun calculatedOrder(vararg brandOrdersGroups: CalculatedBrandOrdersGroup): CalculatedOrder {
        return calculatedOrder(brandOrdersGroups.toList())
    }

    private fun calculatedOrder(brandOrdersGroups: List<CalculatedBrandOrdersGroup>): CalculatedOrder {
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = brandOrdersGroups.associateBy { it.brandToken },
        )
    }

    private fun estimatedShippingCalculatedOrder(shippingCost: FaireMoney): CalculatedOrder {
        return calculatedOrder(
            brandOrdersGroup(brandToken = brandToken, freeShippingReason = null, shippingCost = shippingCost),
        )
    }

    private fun belowMinimumCalculatedOrder(freeShippingReason: FreeShippingReason?): CalculatedOrder {
        val itemTotal = moneyOf(50_00L, CurrencyUnit.USD)
        val item = CalculatedOrderItem(
            type = OrderItem.Type.PRODUCT,
            cartItemToken = Token.generate<CART_ITEM>(),
            orderItemToken = null,
            flashSaleItemToken = null,
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            brandToken = brandToken,
            retailerUnitPrice = itemTotal,
            brandUnitPrice = itemTotal,
            quantity = 1L,
            retailerTotalPrice = itemTotal,
            retailerTotalPriceAfterItemLevelDiscounts = itemTotal,
            brandTotalPrice = itemTotal,
            brandTotalPriceAfterItemLevelDiscounts = itemTotal,
            isPreorder = false,
            shippingWindow = null,
            taxDetails = listOf(),
            itemLevelDiscount = null,
            productCollectionToken = null,
        )
        val group = brandOrdersGroup(
            brandToken = brandToken,
            freeShippingReason = freeShippingReason,
            shippingCost = moneyOf(50_00L, CurrencyUnit.USD),
        )
        return calculatedOrder(group.copy(brandOrders = group.brandOrders.map { it.copy(items = listOf(item)) }))
    }

    private fun brandOrdersGroup(
        brandToken: Token<BRAND>,
        freeShippingReason: FreeShippingReason?,
        shippingCost: FaireMoney?,
        estimationSource: EstimatedShippingCostSource = MODEL_GENERATED,
        appliedBrandPromos: List<BrandPromo> = listOf(),
        evaluatedOrderLevelDiscounts: List<EvaluatedBrandDiscount> = listOf(),
    ): CalculatedBrandOrdersGroup {
        val shipments = listOfNotNull(
            shippingCost?.let { cost ->
                CalculatedShipmentItem(shipmentItemToken = null, retailerCost = cost, estimationSource = estimationSource)
            },
        )
        val brandOrder = CalculatedBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = "Brand ${brandToken.id}",
            items = listOf(),
            retailerCurrency = CurrencyUnit.USD,
            brandCurrency = CurrencyUnit.USD,
            brandToRetailerExchangeRate = CurrencyConversionRate(
                fromCurrency = CurrencyUnit.USD.code,
                toCurrency = CurrencyUnit.USD.code,
                rate = 1.0,
            ),
            isPreorder = false,
            shippingWindow = null,
            freeShippingReason = freeShippingReason,
            evaluatedOrderLevelDiscounts = evaluatedOrderLevelDiscounts,
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, CurrencyUnit.USD),
            shipments = shipments,
        )
        return CalculatedBrandOrdersGroup(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandToken = brandToken,
            brandName = "Brand ${brandToken.id}",
            brandOrders = listOf(brandOrder),
            appliedBrandPromos = appliedBrandPromos,
            rawShippingEstimates = if (shippingCost == null) {
                mapOf()
            } else {
                mapOf(null to ShippingCostEstimate(expectedCost = shippingCost, source = estimationSource))
            },
            freeDutiesReason = null,
        )
    }
}
