package com.faire.carts.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.carts.CalculatedOrderStub
import com.faire.carts.DutiesAndTaxesType.Companion.ESTIMATED_BROKERAGE_FEES
import com.faire.carts.DutiesAndTaxesType.Companion.LANDED_COST
import com.faire.carts.DutiesAndTaxesType.Companion.OUTPUT
import com.faire.carts.MembershipTestUtils
import com.faire.carts.SeededBrandCart
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.orders.FakeInternalOrderCalculatorServiceApi
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LineItemStyle
import com.faire.proto.data.Membership
import com.faire.proto.data.MessagingBannerComponent.MessagingBannerVariant
import com.faire.proto.data.OrderSummaryLineItem
import com.faire.proto.data.OrderSummaryLineItem.LineItemPlacement
import com.faire.proto.data.TaxDetail
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.insider.MembershipEligibility.NAM_V4_LOW
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

private const val SUBTOTAL_CENTS = 150_00L
private const val SHIPPING_CENTS = 15_00L
private const val ZERO_ORDER_TITLE = "You won’t be charged for this order."
private const val ZERO_ORDER_TEXT =
    "Payment information is required to complete all orders on Faire—this helps keep our community safe."

@MiskTest(startService = true)
@TagProductArea(ProductArea.CHECKOUT)
internal class GetCheckoutSummaryScenariosTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var internalOrderCalculatorServiceApi: FakeInternalOrderCalculatorServiceApi

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create(country = USA, currency = USD).setRetailerAddress(USA_ADDRESS)
        membershipUtils.configureAllMembershipBuckets()
    }

    @Test
    fun `keeps the brand with the newest addition first after that item is removed`() {
        val (firstBrand, firstProduct, firstOption) = testSetupHelper.createProduct()
        val (_, secondProduct, secondOption) = testSetupHelper.createProduct()
        val (_, removedProduct, removedOption) = testSetupHelper.createProduct(brand = firstBrand)
        val olderSurvivingItem = retailerUser.addToCart(firstProduct, firstOption, quantity = 20).singleAddedItemToken()
        clock.advance(1, MINUTES)
        val newerSurvivingItem = retailerUser.addToCart(secondProduct, secondOption, quantity = 20).singleAddedItemToken()
        clock.advance(1, MINUTES)
        val removedItem = retailerUser.addToCart(removedProduct, removedOption, quantity = 20).singleAddedItemToken()
        retailerUser.removeFromCart(removedItem)
        calculatedOrderStub.stubEmptyCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            cartItemTokens = listOf(olderSurvivingItem, newerSurvivingItem),
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(),
        )

        getCheckoutSummary()

        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.mainCartItems.map { it.token })
            .containsExactly(olderSurvivingItem.id, newerSurvivingItem.id)
    }

    @Test
    fun `domestic order charges the subtotal and shows estimated shipping in the total`() {
        val brandCart = seedBrandCart()
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(
                subtotal = moneyOf(SUBTOTAL_CENTS, USD),
                shippingCost = moneyOf(SHIPPING_CENTS, USD),
                estimatedShipmentCost = moneyOf(SHIPPING_CENTS, USD),
            ),
            destinationCountry = ISO3166Alpha3.USA,
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(),
        )

        val response = getCheckoutSummary()

        assertLineItems(
            response.cartSummary!!.generalLineItems,
            Triple("Subtotal", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Est. shipping", "$15.00", LineItemStyle.SHIPPING_ESTIMATE),
        )
        assertTotals(response, subTotalCents = 150_00L, totalCents = 165_00L, chargeableTotalCents = 150_00L)
        assertThat(response.cartSummary!!.hasFreeShippingForAllBrands).isFalse()
        assertThat(response.brandsCheckoutData).containsExactlyEntriesOf(
            mapOf(brandCart.brandToken.id to brandCheckoutData(brandCart, estimatedShippingCents = SHIPPING_CENTS)),
        )
        assertThat(response.zeroOrderMessage).isNull()
        assertThat(response.zeroOrderBanner).isNull()
    }

    @Test
    fun `single brand cross border order shows duties excluded from the total and no brand disclaimer`() {
        val brandCart = seedBrandCart()
        val taxDetails = listOf(
            TaxDetail(amount = moneyOf(20_00L, USD), taxType = LANDED_COST),
            TaxDetail(amount = moneyOf(7_50L, USD), taxType = OUTPUT, name = "GST"),
            TaxDetail(amount = moneyOf(5_00L, USD), taxType = ESTIMATED_BROKERAGE_FEES),
        )
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(
                subtotal = moneyOf(SUBTOTAL_CENTS, USD),
                shippingCost = moneyOf(SHIPPING_CENTS, USD),
                estimatedShipmentCost = moneyOf(SHIPPING_CENTS, USD),
            ),
            dutiesTaxesFees = calculatedOrderStub.estimatedDutiesTaxesFees(
                brandToken = brandCart.brandToken,
                taxDetails = taxDetails,
                upfrontDtfBrandTokens = listOf(brandCart.brandToken),
            ),
            destinationCountry = ISO3166Alpha3.CAN,
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(),
        )

        val response = getCheckoutSummary()

        val generalLineItems = response.cartSummary!!.generalLineItems
        assertLineItems(
            generalLineItems,
            Triple("Subtotal", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Est. shipping", "$15.00", LineItemStyle.SHIPPING_ESTIMATE),
            Triple("Est. duties, GST & fees", "$32.50", LineItemStyle.FEES_EXCLUDED_FROM_TOTAL),
        )
        val dutiesLineItem = generalLineItems.last()
        assertThat(dutiesLineItem.lineItemPlacement).isEqualTo(LineItemPlacement.EXCLUDED_FROM_TOTAL)
        assertThat(dutiesLineItem.lineItemMessage?.message)
            .isEqualTo("Hassle-free international order—we handle the import process for you.")
        assertTotals(response, subTotalCents = 150_00L, totalCents = 165_00L, chargeableTotalCents = 150_00L)
        assertThat(response.brandsCheckoutData).containsExactlyEntriesOf(
            mapOf(
                brandCart.brandToken.id to brandCheckoutData(
                    brandCart,
                    estimatedShippingCents = SHIPPING_CENTS,
                    dutiesAndTaxes = taxDetails,
                ),
            ),
        )
        assertThat(response.brandsCheckoutData.getValue(brandCart.brandToken.id).checkoutDisclaimers).isEmpty()
    }

    @Test
    @RunJobs
    fun `insider order gets free shipping and is marked insider eligible`() {
        membershipUtils.grantMembershipEligibility(retailerUser.retailerToken, NAM_V4_LOW)
        membershipUtils.enrollInInsider(
            retailerToken = retailerUser.retailerToken,
            bucketCode = NAM_V4_LOW,
            state = Membership.State.ACTIVE,
        )
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.retailerToken,
            brandToken = brand.token,
            freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
        )
        val brandCart = seedBrandCart(brand)
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(
                subtotal = moneyOf(SUBTOTAL_CENTS, USD),
                shippingCost = moneyOf(0L, USD),
                estimatedShipmentCost = moneyOf(0L, USD),
                freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_NEW_ARRIVAL_OR_EXCLUSIVE,
            ),
            destinationCountry = ISO3166Alpha3.USA,
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(),
        )

        val response = getCheckoutSummary()

        assertLineItems(
            response.cartSummary!!.generalLineItems,
            Triple("Subtotal", "$150.00", LineItemStyle.SUB_TOTAL),
            Triple("Insider shipping", "Free", LineItemStyle.INSIDER_BENEFIT),
        )
        assertTotals(response, subTotalCents = 150_00L, totalCents = 150_00L, chargeableTotalCents = 150_00L)
        assertThat(response.cartSummary!!.hasFreeShippingForAllBrands).isTrue()
        assertThat(response.brandsCheckoutData).containsExactlyEntriesOf(
            mapOf(
                brandCart.brandToken.id to brandCheckoutData(
                    brandCart,
                    estimatedShippingCents = 0L,
                    isEligibleForInsider = true,
                ),
            ),
        )
    }

    @Test
    fun `fully discounted order totals zero and shows the zero order message`() {
        val brandCart = seedBrandCart()
        val discount = BrandDiscount(
            type = BrandDiscount.Type.OPENING_ORDER_DISCOUNT,
            retailerAmount = moneyOf(SUBTOTAL_CENTS, USD),
            freeShipping = true,
        )
        calculatedOrderStub.stubCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            brandCart = brandCart,
            brandOrder = CalculatedBrandOrderFixture(
                subtotal = moneyOf(SUBTOTAL_CENTS, USD),
                shippingCost = moneyOf(0L, USD),
                estimatedShipmentCost = moneyOf(0L, USD),
                discounts = listOf(
                    EvaluatedBrandDiscount(
                        token = null,
                        type = BrandDiscount.Type.OPENING_ORDER_DISCOUNT,
                        retailerAmount = moneyOf(SUBTOTAL_CENTS, USD),
                        freeShipping = true,
                        isBrandFunded = true,
                        brandDiscount = discount,
                    ),
                ),
                freeShippingReason = FreeShippingReason.BRAND_DISCOUNT,
            ),
            destinationCountry = ISO3166Alpha3.USA,
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(),
        )

        val response = getCheckoutSummary()

        assertLineItems(
            response.cartSummary!!.brandLineItems,
            Triple("Brand ${brandCart.brandToken.id}", "$150.00", LineItemStyle.BRAND_NAME_WITH_TOP_MARGIN),
            Triple("Opening Order", "- $150.00", LineItemStyle.BRAND_PROMO),
        )
        assertThat(response.cartSummary!!.generalLineItems.first().value_).isEqualTo("$0.00")
        assertThat(response.cartSummary!!.totalLineItem?.value_).isEqualTo("$0.00")
        assertTotals(response, subTotalCents = 0L, totalCents = 0L, chargeableTotalCents = 0L)
        assertThat(response.cartSummary!!.hasFreeShippingForAllBrands).isTrue()
        assertThat(response.brandsCheckoutData).containsExactlyEntriesOf(
            mapOf(
                brandCart.brandToken.id to brandCheckoutData(
                    brandCart,
                    estimatedShippingCents = 0L,
                    discountTotalCents = -SUBTOTAL_CENTS,
                ),
            ),
        )
        assertThat(response.zeroOrderMessage).isEqualTo(
            InformationMessage(
                title = ZERO_ORDER_TITLE,
                text = ZERO_ORDER_TEXT,
                textColor = "333333",
                backgroundColor = "E2E7F0",
                type = InformationMessage.Type.ZERO_DOLLAR_ORDER,
            ),
        )
        val banner = response.zeroOrderBanner!!
        assertThat(banner.variant).isEqualTo(MessagingBannerVariant.INFO)
        assertThat(banner.label).isEqualTo(ZERO_ORDER_TITLE)
    }

    private fun getCheckoutSummary(): CheckoutSummaryResponseV2 {
        return retailerUser.getCheckoutSummaryOverRpc(GetCheckoutSummaryRequest(loadStrategy = LoadStrategy.FULL))
    }

    private fun assertLineItems(
        lineItems: List<OrderSummaryLineItem>,
        vararg expected: Triple<String, String, LineItemStyle>,
    ) {
        assertThat(lineItems.map { Triple(it.name, it.value_, it.style) }).containsExactly(*expected)
    }

    private fun assertTotals(
        response: CheckoutSummaryResponseV2,
        subTotalCents: Long,
        totalCents: Long,
        chargeableTotalCents: Long,
    ) {
        val cartSummary = response.cartSummary!!
        assertThat(listOf(cartSummary.subTotal, cartSummary.total, cartSummary.chargeableTotal))
            .containsExactly(usd(subTotalCents), usd(totalCents), usd(chargeableTotalCents))
    }

    private fun brandCheckoutData(
        brandCart: SeededBrandCart,
        estimatedShippingCents: Long,
        discountTotalCents: Long? = null,
        isEligibleForInsider: Boolean = false,
        dutiesAndTaxes: List<TaxDetail> = listOf(),
    ): BrandCheckoutData {
        return BrandCheckoutData(
            brandToken = brandCart.brandToken.id,
            brandName = "Brand ${brandCart.brandToken.id}",
            estimatedShippingTotal = usd(estimatedShippingCents),
            discountTotal = discountTotalCents?.let { usd(it) },
            isEligibleForInsider = isEligibleForInsider,
            showInsiderShippingSavings = false,
            hasAuthHold = false,
            dutiesAndTaxes = dutiesAndTaxes,
        )
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = USD.code)

    private fun seedBrandCart(
        brand: BrandEvent = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L),
    ): SeededBrandCart {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(50_00L)
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(1L)
            .build(brand)
        val cartItemTokens = retailerUser.addToCart(product, cases = 3)
            .getAllCartItems()
            .map { it.token!!.toToken<CART_ITEM>() }
        return SeededBrandCart(brandToken = brand.token, cartItemTokens = cartItemTokens)
    }
}
