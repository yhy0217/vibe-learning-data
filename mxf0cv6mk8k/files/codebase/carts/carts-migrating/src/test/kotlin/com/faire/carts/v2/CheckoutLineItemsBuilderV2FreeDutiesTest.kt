package com.faire.carts.v2

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.carts.CoreCartSetting.UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626
import com.faire.carts.migrating.FreeShippingStrikethroughMessageBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.DateFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.orders.BrandDiscountNameProvider
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedShipmentItem
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource.MODEL_GENERATED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingCostEstimate
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import com.faire.settings.Settings
import com.faire.shipments.faireFundedGuaranteedShipping.FakeFaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FREE_DUTIES_LINE_ITEM_NAMES =
    setOf("checkout.duties_with_insider", "checkout.insider_duties", "invoices.import_duties")

@TagProductArea(ProductArea.INSIDER)
internal class CheckoutLineItemsBuilderV2FreeDutiesTest {
    private val settings = mockk<Settings>(relaxed = true)
    private val moneyChanger = mockk<MoneyChanger>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator = mockk<StringTranslator>()
    private val combinedDtfsUxResolver = mockk<CombinedDtfsUxResolver>(relaxed = true)
    private val faireFundedGuaranteedShippingEligibilityChecker = FakeFaireFundedGuaranteedShippingEligibilityChecker()
        .apply {
            isEligible = false
            onGuaranteed = false
            onFlatRate = false
        }

    private val builder = CheckoutLineItemsBuilderV2(
        settings = settings,
        moneyChanger = moneyChanger,
        dateFormatter = mockk<DateFormatter>(relaxed = true),
        moneyFormatter = moneyFormatter,
        stringTranslator = stringTranslator,
        nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>(relaxed = true),
        brandDiscountNameProvider = mockk<BrandDiscountNameProvider>(relaxed = true),
        faireDirectRetailerWithFoiChecker = mockk<FaireDirectRetailerWithFoiChecker>(relaxed = true),
        volumeBasedDiscountService = mockk<CoreVolumeBasedDiscountService>(relaxed = true),
        checkoutLineItemsDutiesTaxesFeesService = mockk<CheckoutLineItemsDutiesTaxesFeesService>(relaxed = true),
        freeShippingStrikethroughMessageBuilder = mockk<FreeShippingStrikethroughMessageBuilder>(relaxed = true),
        combinedDtfsUxResolver = combinedDtfsUxResolver,
        urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true),
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
        retailerUpfrontDtfEligibilityChecker = mockk<RetailerUpfrontDtfEligibilityChecker>(relaxed = true),
        shipmentSubtotalLineItemsBuilder = ShipmentSubtotalLineItemsBuilder(
            stringTranslator = stringTranslator,
            moneyChanger = moneyChanger,
            moneyFormatter = moneyFormatter,
        ),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id, currency = CurrencyUnit.USD.code)

    @BeforeEach
    fun setUp() {
        every { settings.get(UPDATE_ORDER_SUMMARY_BRAND_LINE_ITEM_NAME_WITH_MARGIN_010626) } returns false
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers { firstArg() }
        every { moneyFormatter.format(any<FaireMoney>()) } returns "$0.00"
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.get(any<String>(), *anyVararg()) } answers { firstArg() }
        every { combinedDtfsUxResolver.isEnabled() } returns false
    }

    @Test
    fun `free duties line item is placed on brand line items only when not all brands have free duties`() {
        val eligibleBrand = Token.generate<BRAND>()
        val ineligibleBrand = Token.generate<BRAND>()
        val calculatedOrder = CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandOrdersGroups = mapOf(
                eligibleBrand to brandOrdersGroup(brandToken = eligibleBrand, freeDutiesReason = INSIDER_FREE_DUTIES),
                ineligibleBrand to brandOrdersGroup(brandToken = ineligibleBrand, freeDutiesReason = null),
            ),
        )
        val minimums = calculatedOrder.brandOrdersGroups.keys.associateWith { moneyOf(0L, CurrencyUnit.USD) }

        val generalLineItems = builder.buildGeneralLineItems(
            retailer = retailer,
            displayCurrency = CurrencyUnit.USD,
            calculatedOrder = calculatedOrder,
            addSubTotalLineItem = false,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            isCartPage = false,
            minimumAmountByBrandToken = minimums,
            totalBrokerageFees = moneyOf(0L, CurrencyUnit.USD),
            destinationCountry = null,
            isDutiesTaxesFeesLoading = false,
            isFaireSourceCart = false,
        )
        val brandLineItems = builder.buildBrandLineItems(
            calculatedOrder = calculatedOrder,
            displayCurrency = CurrencyUnit.USD,
            retailer = retailer,
            hasFreeShippingFirstOrderIncentive = false,
            isBrandCartSummary = false,
            minimumAmountByBrandToken = minimums,
        )

        assertThat(generalLineItems).noneMatch { it.name in FREE_DUTIES_LINE_ITEM_NAMES }
        val freeDutiesItem = brandLineItems.single { it.name in FREE_DUTIES_LINE_ITEM_NAMES }
        assertThat(freeDutiesItem.brandToken).isEqualTo(eligibleBrand.id)
        assertThat(freeDutiesItem.style).isEqualTo(LineItemStyle.INSIDER_BENEFIT)
        assertThat(freeDutiesItem.value_).isEqualTo("invoices.free")
    }

    private fun brandOrdersGroup(
        brandToken: Token<BRAND>,
        freeDutiesReason: FreeDutiesReason?,
    ): CalculatedBrandOrdersGroup {
        val shippingCost = moneyOf(10_00L, CurrencyUnit.USD)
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
            freeDutiesReason = freeDutiesReason,
            freeShippingReason = null,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, CurrencyUnit.USD),
            shipments = listOf(
                CalculatedShipmentItem(
                    shipmentItemToken = null,
                    retailerCost = shippingCost,
                    estimationSource = MODEL_GENERATED,
                ),
            ),
            upfrontDutiesTaxesFees = listOf(),
        )
        return CalculatedBrandOrdersGroup(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            brandToken = brandToken,
            brandName = "Brand ${brandToken.id}",
            brandOrders = listOf(brandOrder),
            appliedBrandPromos = listOf(),
            rawShippingEstimates = mapOf(
                null to ShippingCostEstimate(
                    expectedCost = shippingCost,
                    source = MODEL_GENERATED,
                ),
            ),
            freeDutiesReason = freeDutiesReason,
        )
    }
}
