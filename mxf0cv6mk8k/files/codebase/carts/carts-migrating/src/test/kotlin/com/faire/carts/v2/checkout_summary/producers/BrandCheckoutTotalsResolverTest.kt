package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.FakeMoneyChanger
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.orders.CalculatedTaxItem
import com.faire.orders.EvaluatedBrandDiscount
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData.CartItemTaxTotal
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.TaxItem
import com.faire.proto.data.TaxItem.TaxableItemType
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val USD = CurrencyUnit.USD

@TagProductArea(ProductArea.CHECKOUT)
internal class BrandCheckoutTotalsResolverTest {
    private val resolver = BrandCheckoutTotalsResolver(moneyChanger = FakeMoneyChanger())

    @Test
    fun `negates the sum of amount based order level discounts`() {
        val totals = resolve(
            brandOrdersGroup(
                discounts = listOf(
                    evaluatedDiscount(BrandDiscount(retailerAmount = moneyOf(3_00L, USD)), moneyOf(3_00L, USD)),
                    evaluatedDiscount(BrandDiscount(retailerAmount = moneyOf(2_00L, USD)), moneyOf(2_00L, USD)),
                    evaluatedDiscount(BrandDiscount(amountBps = 1_000L), moneyOf(10_00L, USD)),
                ),
            ),
        )

        assertThat(totals.discountTotal).isEqualTo(moneyOf(-5_00L, USD))
    }

    @Test
    fun `returns null discount total when there are no amount based discounts`() {
        val totals = resolve(brandOrdersGroup())

        assertThat(totals.discountTotal).isNull()
    }

    @Test
    fun `uses the raw shipping estimate when not every brand order has free shipping`() {
        val totals = resolve(brandOrdersGroup(shippingCost = moneyOf(12_34L, USD)))

        assertThat(totals.estimatedShippingTotal).isEqualTo(moneyOf(12_34L, USD))
    }

    @Test
    fun `returns zero estimated shipping when every brand order has free shipping`() {
        val totals = resolve(
            brandOrdersGroup(
                shippingCost = moneyOf(12_34L, USD),
                freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            ),
        )

        assertThat(totals.estimatedShippingTotal).isEqualTo(moneyOf(0L, USD))
    }

    @Test
    fun `returns null estimated shipping when there is no raw shipping estimate`() {
        val totals = resolve(brandOrdersGroup(shippingCost = null))

        assertThat(totals.estimatedShippingTotal).isNull()
    }

    @Test
    fun `returns the single catalog brand funded promo alongside all applied promos`() {
        val catalogPromo = BrandPromo(
            token = "catalog",
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.BRAND_PROMOTION,
        )
        val otherPromo = BrandPromo(token = "other")

        val totals = resolve(brandOrdersGroup().copy(appliedBrandPromos = listOf(catalogPromo, otherPromo)))

        assertThat(totals.brandPromo).isEqualTo(catalogPromo)
        assertThat(totals.brandPromos).containsExactly(catalogPromo, otherPromo)
    }

    @Test
    fun `resolves cart item and shipping tax totals`() {
        val cartItemToken = Token.generate<CART_ITEM>()
        val group = brandOrdersGroup()
        val groupWithTaxes = group.copy(
            brandOrders = group.brandOrders.map { brandOrder ->
                brandOrder.copy(
                    taxItems = listOf(
                        taxItem(50L, TaxableItemType.ORDER_ITEM, cartItemToken),
                        taxItem(25L, TaxableItemType.ORDER_ITEM, cartItemToken),
                        taxItem(12L, TaxableItemType.SHIPPING, cartItemToken = null),
                    ),
                )
            },
        )

        val totals = resolve(groupWithTaxes)

        assertThat(totals.cartItemTaxTotals).containsExactly(
            CartItemTaxTotal(cartItemToken = cartItemToken.id, taxTotal = moneyOf(75L, USD)),
        )
        assertThat(totals.shippingTaxTotal).isEqualTo(moneyOf(12L, USD))
    }

    private fun resolve(group: CalculatedBrandOrdersGroup): BrandCheckoutTotals = resolver.resolve(
        calculatedBrandOrdersGroup = group,
        retailerCurrency = USD,
        displayCurrency = USD,
    )

    private fun brandOrdersGroup(
        shippingCost: FaireMoney? = null,
        freeShippingReason: FreeShippingReason? = null,
        discounts: List<EvaluatedBrandDiscount> = listOf(),
    ): CalculatedBrandOrdersGroup = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
        retailerToken = Token.generate<RETAILER>(),
        displayCurrency = USD,
        brands = mapOf(
            Token.generate<BRAND>() to CalculatedBrandOrderFixture(
                subtotal = moneyOf(100_00L, USD),
                shippingCost = shippingCost,
                discounts = discounts,
                freeShippingReason = freeShippingReason,
            ),
        ),
    ).brandOrdersGroups.values.single()

    private fun evaluatedDiscount(brandDiscount: BrandDiscount, retailerAmount: FaireMoney): EvaluatedBrandDiscount =
        EvaluatedBrandDiscount(
            token = null,
            type = BrandDiscount.Type.OPENING_ORDER_DISCOUNT,
            retailerAmount = retailerAmount,
            freeShipping = false,
            isBrandFunded = true,
            brandDiscount = brandDiscount,
        )

    private fun taxItem(
        amountCents: Long,
        taxableItemType: TaxableItemType,
        cartItemToken: Token<CART_ITEM>?,
    ): CalculatedTaxItem = CalculatedTaxItem(
        taxType = TaxItem.Type.SALES_TAX,
        taxableItemType = taxableItemType,
        name = "Sales Tax",
        amount = moneyOf(amountCents, USD),
        brandAmount = moneyOf(amountCents, USD),
        taxRate = 0.0725,
        country = Country.USA.iso3166alpha3,
        cartItemToken = cartItemToken,
    )
}
