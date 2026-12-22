package com.faire.carts.actions

import com.faire.carts.CalculatedOrderStub
import com.faire.carts.DutiesAndTaxesType.Companion.ESTIMATED_BROKERAGE_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.LANDED_COST
import com.faire.carts.DutiesAndTaxesType.Companion.OUTPUT
import com.faire.carts.SeededBrandCart
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.migrating.CartsMigratingSetting.ENABLE_COMBINED_DTFS_UX_260727
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.ProtoDutiesTaxesFees
import com.faire.proto.data.ProtoEstimatedBrandTaxDetails
import com.faire.proto.data.TaxDetail
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartSummaryBrokerageFeeEstimatesTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_COMBINED_DTFS_UX_260727, true)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `cart summary with brokerage fee experiment enabled shows Est shipping with tooltip`() {
        val brandCart = seedBrandCart()
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(subtotal = moneyOf(666_66L, USD)),
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(brandCart.brandToken, fixedTaxDetails),
        )
        val summary = getCartSummary(brandCart.brandToken)
        val shippingLineItem = summary.cartSummary!!.generalLineItems.single { it.name == "Est. shipping" }
        assertThat(shippingLineItem.value_).isEqualTo("TBD")
        assertThat(shippingLineItem.tooltipText).isEqualTo("Shipping is estimated and may change when a brand fulfills the order.")
        assertThat(summary.dtfLineItems().single().valueMoney).isEqualToUSD(100_00L)
    }

    @Test
    fun `cart summary uses fallback brokerage fee percentage when no estimate exists`() {
        val brandCart = seedBrandCart()
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(subtotal = moneyOf(500_00L, USD)),
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(brandCart.brandToken, listOf(TaxDetail(amount = moneyOf(25_00L, USD), taxType = ESTIMATED_BROKERAGE_FEES))),
        )
        val summary = getCartSummary(brandCart.brandToken)
        assertThat(summary.cartSummary).isNotNull()
        assertThat(summary.cartToken).isEqualTo(retailerUser.cartToken.id)
        assertThat(summary.cartSummary!!.subTotal).isEqualToUSD(500_00L)
        assertThat(summary.brandCartSummaries.getValue(brandCart.brandToken.id).total).isEqualToUSD(500_00L)
        assertBrandCombinedDtfLine(summary, brandCart.brandToken, 25_00L)
    }

    @Test
    fun `cart summary with multiple brands calculates summaries correctly`() {
        val brandCarts = List(2) { seedBrandCart() }
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandOrders = brandCarts.associateWith { CalculatedBrandOrderFixture(subtotal = moneyOf(300_00L, USD)) },
            dutiesTaxesFees = dutiesTaxesFeesFor(brandCarts),
            destinationCountry = ISO3166Alpha3.USA,
        )
        val summary = getCartSummary(*brandCarts.map { it.brandToken }.toTypedArray())
        assertThat(summary.cartSummary!!.subTotal).isEqualToUSD(600_00L)
        assertThat(summary.brandCartSummaries.values).allSatisfy { assertThat(it.total).isEqualToUSD(300_00L) }
        assertThat(brandCarts).allSatisfy { assertBrandCombinedDtfLine(summary, it.brandToken, 100_00L) }
        assertThat(summary.dtfLineItems().single().valueMoney).isEqualToUSD(200_00L)
    }

    @Test
    fun `cart summary with multiple brands fetches brokerage fees once and calculates consistent totals`() {
        val brandCarts = List(3) { seedBrandCart() }
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandOrders = brandCarts.associateWith { CalculatedBrandOrderFixture(subtotal = moneyOf(300_00L, USD)) },
            dutiesTaxesFees = dutiesTaxesFeesFor(brandCarts),
            destinationCountry = ISO3166Alpha3.USA,
        )
        val summary = getCartSummary(*brandCarts.map { it.brandToken }.toTypedArray())
        assertThat(summary.cartSummary!!.subTotal).isEqualToUSD(900_00L)
        assertThat(summary.brandCartSummaries.values).allSatisfy { assertThat(it.total).isEqualToUSD(300_00L) }
        assertThat(brandCarts).allSatisfy { assertBrandCombinedDtfLine(summary, it.brandToken, 100_00L) }
        assertThat(summary.dtfLineItems().single().valueMoney).isEqualToUSD(300_00L)
    }

    @Test
    fun `cart summary shows brand not ready for checkout in brand summaries`() {
        val brandCart = seedBrandCart(firstOrderMinimumAmountCents = 500_00L)
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD)),
            cartItemTokens = listOf(),
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(brandCart.brandToken, fixedTaxDetails),
        )
        val summary = getCartSummary(brandCart.brandToken)
        assertThat(summary.brandCartSummaries.getValue(brandCart.brandToken.id).brandCartState).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        assertBrandCombinedDtfLine(summary, brandCart.brandToken, 100_00L)
    }

    @Test
    fun `cart summary with mix of ready and not ready brands only includes ready brands in cart total`() {
        val readyBrandCart = seedBrandCart()
        val notReadyBrandCart = seedBrandCart(firstOrderMinimumAmountCents = 500_00L)
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = readyBrandCart,
            brandOrder = CalculatedBrandOrderFixture(subtotal = moneyOf(300_00L, USD)),
            dutiesTaxesFees = dutiesTaxesFeesFor(listOf(readyBrandCart, notReadyBrandCart)),
            individualOrders = listOf(calculatedOrderOf(readyBrandCart, 300_00L), calculatedOrderOf(notReadyBrandCart, 100_00L)),
        )
        val summary = getCartSummary(readyBrandCart.brandToken, notReadyBrandCart.brandToken)
        assertThat(summary.brandCartSummaries.getValue(readyBrandCart.brandToken.id).brandCartState).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        assertThat(summary.brandCartSummaries.getValue(notReadyBrandCart.brandToken.id).brandCartState).isNotEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        assertThat(summary.brandCartSummaries.getValue(readyBrandCart.brandToken.id).total).isEqualToUSD(300_00L)
        assertThat(summary.brandCartSummaries.getValue(notReadyBrandCart.brandToken.id).total).isEqualToUSD(100_00L)
        assertThat(summary.cartSummary!!.subTotal).isEqualToUSD(300_00L)
        assertBrandCombinedDtfLine(summary, readyBrandCart.brandToken, 100_00L)
        assertBrandCombinedDtfLine(summary, notReadyBrandCart.brandToken, 100_00L)
        assertThat(summary.dtfLineItems().single().valueMoney).isEqualToUSD(100_00L)
    }

    @Test
    fun `cart summary with multiple brands and ORDER-level capped discount calculates correctly`() {
        val brandCarts = List(2) { seedBrandCart() }
        val discount = EvaluatedBrandDiscount.create(
            BrandDiscount(type = BrandDiscount.Type.FIRST_ORDER_INCENTIVE_DISCOUNT, retailerAmount = moneyOf(100_00L, USD), isBrandFunded = true),
            moneyOf(100_00L, USD),
        )
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandOrders = brandCarts.associateWith { CalculatedBrandOrderFixture(subtotal = moneyOf(300_00L, USD), discounts = listOf(discount)) },
            dutiesTaxesFees = dutiesTaxesFeesFor(brandCarts),
            destinationCountry = ISO3166Alpha3.USA,
        )
        val summary = getCartSummary(*brandCarts.map { it.brandToken }.toTypedArray())
        assertThat(summary.cartSummary!!.subTotal).isEqualToUSD(600_00L)
        assertThat(summary.brandCartSummaries.values.map { it.total }).containsExactlyInAnyOrder(moneyOf(200_00L, USD), moneyOf(200_00L, USD))
        assertThat(brandCarts).allSatisfy { assertBrandCombinedDtfLine(summary, it.brandToken, 100_00L) }
    }

    private fun getCartSummary(vararg brandTokens: Token<BRAND>): CartSummaryResponseV2 =
        retailerUser.getCartSummary(brandTokens.map { it.id }, loadStrategy = LoadStrategy.FULL)

    private fun seedBrandCart(firstOrderMinimumAmountCents: Long = 100_00L): SeededBrandCart {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = firstOrderMinimumAmountCents)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val cartItemToken = retailerUser.addToCart(product, testSetupHelper.createProductOption(product.token), quantity = 10L).getAllCartItems().single {
            it.productToken == product.token.id
        }.token!!.toToken<CART_ITEM>()
        return SeededBrandCart(brandToken = brand.token, cartItemTokens = listOf(cartItemToken))
    }

    private fun calculatedOrderOf(
        brandCart: SeededBrandCart,
        subtotalCents: Long,
        discounts: List<EvaluatedBrandDiscount> = listOf(),
    ): CalculatedOrder =
        CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(retailerToken = retailerUser.retailerToken, displayCurrency = USD, brands = mapOf(brandCart.brandToken to CalculatedBrandOrderFixture(subtotal = moneyOf(subtotalCents, USD), discounts = discounts)))

    private fun dutiesTaxesFeesFor(brands: List<SeededBrandCart>): ProtoDutiesTaxesFees {
        return ProtoDutiesTaxesFees(
            estimatedByBrandToken = brands.associate { it.brandToken.id to ProtoEstimatedBrandTaxDetails(taxDetails = fixedTaxDetails) },
        )
    }

    private val fixedTaxDetails = listOf(TaxDetail(amount = moneyOf(50_00L, USD), taxType = LANDED_COST), TaxDetail(amount = moneyOf(30_00L, USD), taxType = OUTPUT, name = "GST"), TaxDetail(amount = moneyOf(20_00L, USD), taxType = ESTIMATED_BROKERAGE_FEES))

    private fun assertBrandCombinedDtfLine(summary: CartSummaryResponseV2, brandToken: Token<BRAND>, expectedCents: Long) {
        assertThat(
            summary.brandCartSummaries.getValue(brandToken.id).orderSummaryLineItems.filter {
                it.style == LineItemStyle.FEES_EXCLUDED_FROM_TOTAL
            }.map { it.valueMoney },
        ).containsExactly(moneyOf(expectedCents, USD))
    }

    private fun CartSummaryResponseV2.dtfLineItems(): List<OrderSummaryLineItem> =
        cartSummary!!.generalLineItems.filter { it.style == LineItemStyle.FEES_EXCLUDED_FROM_TOTAL }
}
