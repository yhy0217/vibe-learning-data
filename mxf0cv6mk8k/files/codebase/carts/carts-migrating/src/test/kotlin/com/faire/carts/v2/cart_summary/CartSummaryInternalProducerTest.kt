package com.faire.carts.v2.cart_summary

import com.faire.carts.BuildLineItemsResult
import com.faire.carts.migrating.CurrencyConversionDisclaimerBuilder
import com.faire.carts.v2.BrandStatsTestFixture
import com.faire.carts.v2.CheckoutLineItemsBuilderV2
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.OrderWithIndividualOrders
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryInternalProducerTest {

    private val currencyConversionDisclaimerBuilder = mockk<CurrencyConversionDisclaimerBuilder>()
    private val checkoutLineItemsBuilder = mockk<CheckoutLineItemsBuilderV2>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val cartSummaryLineItemsService = mockk<CartSummaryLineItemsService>()

    private val producer = CartSummaryInternalProducer(
        currencyConversionDisclaimerBuilder = currencyConversionDisclaimerBuilder,
        checkoutLineItemsBuilder = checkoutLineItemsBuilder,
        moneyChanger = moneyChanger,
        cartSummaryLineItemsService = cartSummaryLineItemsService,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = "USD")

    @Test
    fun `produce returns cart summary with correct values for single brand`() {
        val expectedTotal = moneyOf(1000_00L, currency)
        val expectedSubTotal = moneyOf(900_00L, currency)
        val expectedChargeableTotal = moneyOf(950_00L, currency)
        val shippingCost = moneyOf(50_00L, currency)
        val brandStats = mapOf(brandToken to BrandStatsTestFixture.create(brandToken = brandToken))

        val expectedBrandLineItems = listOf(OrderSummaryLineItem(name = "Brand Items"))
        val expectedGeneralLineItems = listOf(OrderSummaryLineItem(name = "Shipping"))
        val expectedTotalLineItem = OrderSummaryLineItem(name = "Total")

        val calculatedOrder = mockk<CalculatedOrder> {
            every { brandOrdersGroups } returns mapOf(
                brandToken to mockk<CalculatedBrandOrdersGroup> {
                    every { brandOrders } returns listOf()
                    every { rawShippingEstimates } returns mapOf()
                },
            )
            every { retailerInstrumentTotal() } returns expectedTotal
            every { retailerShippingCost() } returns shippingCost
            every { retailerCurrency } returns currency
        }

        val orderWithIndividualOrders = OrderWithIndividualOrders(
            mainOrder = calculatedOrder,
            individualOrders = listOf(),
        )

        val lineItemsResult = BuildLineItemsResult(
            brandLineItems = expectedBrandLineItems,
            generalLineItems = expectedGeneralLineItems,
            totalLineItem = expectedTotalLineItem,
            total = expectedTotal,
        )

        every {
            cartSummaryLineItemsService.buildLineItems(
                retailer = retailer,
                currency = currency,
                calculatedOrder = calculatedOrder,
                useBrandTotalLabel = true,
                isBrandCartSummary = false,
                isSideCart = false,
                minimumAmountByBrandToken = mapOf(),
                estimatedDutiesAndTaxesForBrand = mapOf(),
                totalBrokerageFees = any(),
                isFaireSourceCart = false,
                destinationCountry = null,
                guaranteedDtfBrandTokens = setOf(),
                isDutiesTaxesFeesLoading = false,
                ddpCoveredDutiesBrandTokens = setOf(),
                brandStatsByBrandToken = brandStats,
            )
        } returns lineItemsResult

        every {
            currencyConversionDisclaimerBuilder.buildDisclaimer(currency, currency, expectedTotal)
        } returns null

        every { checkoutLineItemsBuilder.generalLevelSubtotal(calculatedOrder) } returns expectedSubTotal
        every { moneyChanger.convert(expectedSubTotal, currency) } returns expectedSubTotal
        every { moneyChanger.convert(expectedTotal, currency) } returns expectedTotal

        val result = producer.produce(
            orderWithIndividualOrders = orderWithIndividualOrders,
            currency = currency,
            retailer = retailer,
            brandStats = brandStats,
            minimumAmountByBrandToken = mapOf(),
            estimatedDutiesAndTaxesForBrand = mapOf(),
            brokerageFeesByBrand = mapOf(),
            isFaireSourceCart = false,
            isSideCart = false,
            destinationCountry = null,
            upfrontDtfBrandTokens = setOf(),
            ddpCoveredDutiesBrandTokens = setOf(),
            isDutiesTaxesFeesRefreshEnabled = true,
        )

        with(result) {
            assertThat(brandLineItems).isEqualTo(expectedBrandLineItems)
            assertThat(generalLineItems).isEqualTo(expectedGeneralLineItems)
            assertThat(totalLineItem).isEqualTo(expectedTotalLineItem)
            assertThat(subTotal).isEqualTo(expectedSubTotal)
            assertThat(total).isEqualTo(expectedTotal)
            assertThat(chargeableTotal).isEqualTo(expectedChargeableTotal)
            assertThat(hasFreeShippingForAllBrands).isTrue()
        }
    }

    @Test
    fun `produce returns cart summary with useBrandTotalLabel false for multiple brands`() {
        val brandToken2 = Token.generate<BRAND>()
        val expectedTotal = moneyOf(2000_00L, currency)
        val expectedSubTotal = moneyOf(1800_00L, currency)
        val shippingCost = moneyOf(100_00L, currency)
        val brokerageFee1 = moneyOf(50_00L, currency)
        val brokerageFee2 = moneyOf(30_00L, currency)
        val totalBrokerageFees = moneyOf(80_00L, currency)
        val brandStats = mapOf(
            brandToken to BrandStatsTestFixture.create(brandToken = brandToken),
            brandToken2 to BrandStatsTestFixture.create(brandToken = brandToken2),
        )

        val expectedTotalLineItem = OrderSummaryLineItem(name = "Total")

        val calculatedOrder = mockk<CalculatedOrder> {
            every { brandOrdersGroups } returns mapOf(
                brandToken to mockk<CalculatedBrandOrdersGroup> {
                    every { brandOrders } returns listOf()
                    every { rawShippingEstimates } returns mapOf()
                },
                brandToken2 to mockk<CalculatedBrandOrdersGroup> {
                    every { brandOrders } returns listOf()
                    every { rawShippingEstimates } returns mapOf()
                },
            )
            every { retailerInstrumentTotal() } returns expectedTotal
            every { retailerShippingCost() } returns shippingCost
            every { retailerCurrency } returns currency
        }

        val orderWithIndividualOrders = OrderWithIndividualOrders(
            mainOrder = calculatedOrder,
            individualOrders = listOf(),
        )

        val lineItemsResult = BuildLineItemsResult(
            brandLineItems = listOf(),
            generalLineItems = listOf(),
            totalLineItem = expectedTotalLineItem,
            total = expectedTotal,
        )

        every {
            cartSummaryLineItemsService.buildLineItems(
                retailer = retailer,
                currency = currency,
                calculatedOrder = calculatedOrder,
                useBrandTotalLabel = false,
                isBrandCartSummary = false,
                isSideCart = false,
                minimumAmountByBrandToken = mapOf(),
                estimatedDutiesAndTaxesForBrand = mapOf(),
                totalBrokerageFees = totalBrokerageFees,
                isFaireSourceCart = false,
                destinationCountry = null,
                guaranteedDtfBrandTokens = setOf(),
                isDutiesTaxesFeesLoading = false,
                ddpCoveredDutiesBrandTokens = setOf(),
                brandStatsByBrandToken = brandStats,
            )
        } returns lineItemsResult

        every {
            currencyConversionDisclaimerBuilder.buildDisclaimer(currency, currency, expectedTotal)
        } returns null

        every { checkoutLineItemsBuilder.generalLevelSubtotal(calculatedOrder) } returns expectedSubTotal
        every { moneyChanger.convert(expectedSubTotal, currency) } returns expectedSubTotal
        every { moneyChanger.convert(expectedTotal, currency) } returns expectedTotal

        val result = producer.produce(
            orderWithIndividualOrders = orderWithIndividualOrders,
            currency = currency,
            retailer = retailer,
            brandStats = brandStats,
            minimumAmountByBrandToken = mapOf(),
            estimatedDutiesAndTaxesForBrand = mapOf(),
            brokerageFeesByBrand = mapOf(
                brandToken to brokerageFee1,
                brandToken2 to brokerageFee2,
            ),
            isFaireSourceCart = false,
            isSideCart = false,
            destinationCountry = null,
            upfrontDtfBrandTokens = setOf(),
            ddpCoveredDutiesBrandTokens = setOf(),
            isDutiesTaxesFeesRefreshEnabled = true,
        )

        with(result) {
            assertThat(brandLineItems).isEmpty()
            assertThat(generalLineItems).isEmpty()
            assertThat(totalLineItem).isEqualTo(expectedTotalLineItem)
            assertThat(total).isEqualTo(expectedTotal)
        }
    }

    @Test
    fun `produce marks duties and tax line items as loading when refresh is disabled`() {
        val expectedTotal = moneyOf(1000_00L, currency)
        val expectedSubTotal = moneyOf(900_00L, currency)
        val shippingCost = moneyOf(50_00L, currency)
        val brandStats = mapOf(brandToken to BrandStatsTestFixture.create(brandToken = brandToken))
        var isDutiesTaxesFeesLoading: Boolean? = null

        val calculatedOrder = mockk<CalculatedOrder> {
            every { brandOrdersGroups } returns mapOf(
                brandToken to mockk<CalculatedBrandOrdersGroup> {
                    every { brandOrders } returns listOf()
                    every { rawShippingEstimates } returns mapOf()
                },
            )
            every { retailerInstrumentTotal() } returns expectedTotal
            every { retailerShippingCost() } returns shippingCost
            every { retailerCurrency } returns currency
        }

        val orderWithIndividualOrders = OrderWithIndividualOrders(
            mainOrder = calculatedOrder,
            individualOrders = listOf(),
        )

        val lineItemsResult = BuildLineItemsResult(
            brandLineItems = listOf(),
            generalLineItems = listOf(OrderSummaryLineItem(name = "Est. duties")),
            totalLineItem = OrderSummaryLineItem(name = "Total"),
            total = expectedTotal,
        )

        every {
            cartSummaryLineItemsService.buildLineItems(
                retailer = retailer,
                currency = currency,
                calculatedOrder = calculatedOrder,
                useBrandTotalLabel = true,
                isBrandCartSummary = false,
                isSideCart = false,
                minimumAmountByBrandToken = mapOf(),
                estimatedDutiesAndTaxesForBrand = mapOf(),
                totalBrokerageFees = any(),
                isFaireSourceCart = false,
                destinationCountry = null,
                guaranteedDtfBrandTokens = setOf(),
                isDutiesTaxesFeesLoading = match { value ->
                    isDutiesTaxesFeesLoading = value
                    true
                },
                ddpCoveredDutiesBrandTokens = setOf(),
                brandStatsByBrandToken = brandStats,
            )
        } returns lineItemsResult

        every {
            currencyConversionDisclaimerBuilder.buildDisclaimer(currency, currency, expectedTotal)
        } returns null

        every { checkoutLineItemsBuilder.generalLevelSubtotal(calculatedOrder) } returns expectedSubTotal
        every { moneyChanger.convert(expectedSubTotal, currency) } returns expectedSubTotal
        every { moneyChanger.convert(expectedTotal, currency) } returns expectedTotal

        producer.produce(
            orderWithIndividualOrders = orderWithIndividualOrders,
            currency = currency,
            retailer = retailer,
            brandStats = brandStats,
            minimumAmountByBrandToken = mapOf(),
            estimatedDutiesAndTaxesForBrand = mapOf(),
            brokerageFeesByBrand = mapOf(),
            isFaireSourceCart = false,
            isSideCart = false,
            destinationCountry = null,
            upfrontDtfBrandTokens = setOf(),
            ddpCoveredDutiesBrandTokens = setOf(),
            isDutiesTaxesFeesRefreshEnabled = false,
        )

        assertThat(isDutiesTaxesFeesLoading).isTrue()
    }
}
