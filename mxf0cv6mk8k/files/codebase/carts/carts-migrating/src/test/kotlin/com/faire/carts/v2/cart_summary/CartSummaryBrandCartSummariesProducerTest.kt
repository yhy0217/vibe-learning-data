package com.faire.carts.v2.cart_summary

import com.faire.carts.BuildLineItemsResult
import com.faire.carts.migrating.CurrencyConversionDisclaimerBuilder
import com.faire.carts.v2.BrandStats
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
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryBrandCartSummariesProducerTest {
    private val checkoutLineItemsBuilder = mockk<CheckoutLineItemsBuilderV2>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val currencyConversionDisclaimerBuilder = mockk<CurrencyConversionDisclaimerBuilder>()
    private val cartSummaryLineItemsService = mockk<CartSummaryLineItemsService>()

    private val producer = CartSummaryBrandCartSummariesProducer(
        checkoutLineItemsBuilder = checkoutLineItemsBuilder,
        moneyChanger = moneyChanger,
        currencyConversionDisclaimerBuilder = currencyConversionDisclaimerBuilder,
        cartSummaryLineItemsService = cartSummaryLineItemsService,
        brandPromoDescriptions = mockk(),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currency = CurrencyUnit.USD
    private val retailer = Retailer(token = retailerToken.id, currency = "USD")

    @Test
    fun `produce returns empty map when individual orders and brand stats are empty`() {
        val result = produce(brandStats = mapOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `produce returns a zeroed below-minimum summary per brand when individual orders are empty`() {
        val brandName = "Test Brand"
        val expectedTotalLineItem = OrderSummaryLineItem(name = "Brand Total")
        val zero = moneyOf(0L, currency)
        val brandStats = mapOf(
            brandToken to BrandStats(
                brandToken = brandToken,
                brandName = brandName,
                minimumAmount = moneyOf(100_00L, currency),
                maximumAmount = moneyOf(1000_00L, currency),
                availableToShipTotal = zero,
                itemTotal = zero,
                originalItemTotal = zero,
                amountBelowMinimum = moneyOf(100_00L, currency),
                amountOverMaximum = zero,
                brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
            ),
        )

        every {
            checkoutLineItemsBuilder.buildTotalLineItem(
                retailer = retailer,
                totalMoney = zero,
                displayCurrency = currency,
                useBrandTotalLabel = true,
                calculatedOrder = CalculatedOrder(
                    retailerToken = retailerToken,
                    retailerCurrency = currency,
                    brandOrdersGroups = mapOf(),
                ),
                hasDeferredShippingEstimates = false,
                minimumAmountByBrandToken = mapOf(),
            )
        } returns expectedTotalLineItem

        val result = produce(brandStats = brandStats)
        val summary = result.getValue(brandToken.id)
        val expectedBrandTokenId = brandToken.id

        assertThat(result).hasSize(1)
        with(summary) {
            assertThat(this.brandToken).isEqualTo(expectedBrandTokenId)
            assertThat(this.brandName).isEqualTo(brandName)
            assertThat(discountTotal).isEqualTo(zero)
            assertThat(brandPromo).isNull()
            assertThat(brandPromos).isEmpty()
            assertThat(isEligibleForInsider).isFalse()
            assertThat(total).isEqualTo(zero)
            assertThat(orderSummaryLineItems).containsExactly(expectedTotalLineItem)
            assertThat(disclaimer).isNull()
            assertThat(brandCartState).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        }
    }

    @Test
    fun `produce marks brand duties and tax line items as loading when refresh is disabled`() {
        val brandName = "Test Brand"
        val expectedTotal = moneyOf(100_00L, currency)
        val brandStats = mapOf(
            brandToken to BrandStats(
                brandToken = brandToken,
                brandName = brandName,
                minimumAmount = moneyOf(100_00L, currency),
                maximumAmount = moneyOf(1000_00L, currency),
                availableToShipTotal = expectedTotal,
                itemTotal = expectedTotal,
                originalItemTotal = expectedTotal,
                amountBelowMinimum = moneyOf(0L, currency),
                amountOverMaximum = moneyOf(0L, currency),
                brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
            ),
        )
        var isDutiesTaxesFeesLoading: Boolean? = null
        val brandOrdersGroup = CalculatedBrandOrdersGroup(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandToken = brandToken,
            brandName = brandName,
            brandOrders = listOf(),
            appliedBrandPromos = listOf(),
            rawShippingEstimates = mapOf(),
            freeDutiesReason = null,
        )
        val calculatedOrder = CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = currency,
            brandOrdersGroups = mapOf(brandToken to brandOrdersGroup),
        )

        every {
            cartSummaryLineItemsService.buildLineItems(
                retailer = retailer,
                currency = currency,
                calculatedOrder = calculatedOrder,
                useItemTotalTitle = true,
                addSubTotalLineItem = false,
                useBrandTotalLabel = true,
                isBrandCartSummary = true,
                isSideCart = false,
                minimumAmountByBrandToken = mapOf(),
                estimatedDutiesAndTaxesForBrand = mapOf(),
                totalBrokerageFees = any(),
                guaranteedDtfBrandTokens = setOf(),
                destinationCountry = null,
                isDutiesTaxesFeesLoading = match { value ->
                    isDutiesTaxesFeesLoading = value
                    true
                },
                ddpCoveredDutiesBrandTokens = setOf(),
                brandStatsByBrandToken = brandStats,
            )
        } returns BuildLineItemsResult(
            brandLineItems = listOf(),
            generalLineItems = listOf(OrderSummaryLineItem(name = "Est. duties")),
            totalLineItem = OrderSummaryLineItem(name = "Total"),
            total = expectedTotal,
        )

        every {
            currencyConversionDisclaimerBuilder.buildDisclaimer(currency, currency, expectedTotal)
        } returns null

        every { moneyChanger.convert(any(), currency) } answers { firstArg() }

        produce(
            brandStats = brandStats,
            individualOrders = listOf(calculatedOrder),
            isDutiesTaxesFeesRefreshEnabled = false,
        )

        assertThat(isDutiesTaxesFeesLoading).isTrue()
    }

    private fun produce(
        brandStats: Map<Token<BRAND>, BrandStats>,
        individualOrders: List<CalculatedOrder> = listOf(),
        isDutiesTaxesFeesRefreshEnabled: Boolean = false,
    ): Map<String, CartSummaryResponseV2.BrandCartSummary> {
        return producer.produce(
            retailer = retailer,
            currency = currency,
            orderWithIndividualOrders = OrderWithIndividualOrders(
                mainOrder = mockk(),
                individualOrders = individualOrders,
            ),
            brandStats = brandStats,
            isSideCart = false,
            minimumAmountByBrandToken = mapOf(),
            estimatedDutiesAndTaxesForBrand = mapOf(),
            brokerageFeesByBrand = mapOf(),
            upfrontDtfBrandTokens = setOf(),
            ddpCoveredDutiesBrandTokens = setOf(),
            destinationCountry = null,
            dedupedInsiderEligibleByBrand = mapOf(),
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            isFaireSourceCart = false,
        )
    }
}
