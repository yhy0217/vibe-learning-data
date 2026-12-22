package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedTaxItem
import com.faire.proto.data.TaxItem
import com.faire.proto.data.TaxItem.TaxableItemType
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val usd = CurrencyUnit.USD

@TagProductArea(ProductArea.CHECKOUT)
internal class CartItemTaxTotalsResolverTest {
    @Test
    fun `groups order item taxes by cart item and sums shipping taxes separately`() {
        val itemA = Token.generate<CART_ITEM>()
        val itemB = Token.generate<CART_ITEM>()

        val result = CartItemTaxTotalsResolver.resolve(
            taxItems = listOf(
                taxItem(50L, cartItemToken = itemA),
                taxItem(25L, cartItemToken = itemA),
                taxItem(30L, cartItemToken = itemB),
                taxItem(12L, taxableItemType = TaxableItemType.SHIPPING),
            ),
            retailerCurrency = usd,
        )

        assertThat(result.taxTotalByCartItemToken).containsOnlyKeys(itemA, itemB)
        assertThat(result.taxTotalByCartItemToken[itemA]).isEqualTo(moneyOf(75L, usd))
        assertThat(result.taxTotalByCartItemToken[itemB]).isEqualTo(moneyOf(30L, usd))
        assertThat(result.shippingTaxTotal).isEqualTo(moneyOf(12L, usd))
    }

    @Test
    fun `skips order item taxes without a cart item token and informational taxes`() {
        val itemA = Token.generate<CART_ITEM>()

        val result = CartItemTaxTotalsResolver.resolve(
            taxItems = listOf(
                taxItem(50L, cartItemToken = itemA),
                taxItem(99L, cartItemToken = null),
                taxItem(40L, cartItemToken = itemA, taxType = TaxItem.Type.VAT_REVERSE_CHARGE),
            ),
            retailerCurrency = usd,
        )

        assertThat(result.taxTotalByCartItemToken).containsOnlyKeys(itemA)
        assertThat(result.taxTotalByCartItemToken[itemA]).isEqualTo(moneyOf(50L, usd))
        assertThat(result.shippingTaxTotal).isNull()
    }

    @Test
    fun `returns empty result when there are no tax items`() {
        val result = CartItemTaxTotalsResolver.resolve(taxItems = listOf(), retailerCurrency = usd)

        assertThat(result.taxTotalByCartItemToken).isEmpty()
        assertThat(result.shippingTaxTotal).isNull()
    }

    private fun taxItem(
        amountCents: Long,
        taxableItemType: TaxableItemType = TaxableItemType.ORDER_ITEM,
        cartItemToken: Token<CART_ITEM>? = null,
        taxType: TaxItem.Type = TaxItem.Type.SALES_TAX,
    ): CalculatedTaxItem {
        return CalculatedTaxItem(
            taxType = taxType,
            taxableItemType = taxableItemType,
            name = "Sales Tax",
            amount = moneyOf(amountCents, usd),
            brandAmount = moneyOf(amountCents, usd),
            taxRate = 0.0725,
            country = Country.USA.iso3166alpha3,
            cartItemToken = cartItemToken,
        )
    }
}
