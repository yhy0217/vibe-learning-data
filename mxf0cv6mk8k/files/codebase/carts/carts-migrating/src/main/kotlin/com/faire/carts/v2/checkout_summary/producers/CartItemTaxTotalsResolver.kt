package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.money.sumOrZeroOf
import com.faire.orders.CalculatedTaxItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TaxItem.TaxableItemType
import org.joda.money.CurrencyUnit

internal data class BrandCartItemTaxTotals(
    val taxTotalByCartItemToken: Map<Token<CART_ITEM>, FaireMoney>,
    val shippingTaxTotal: FaireMoney?,
)

/**
 * Aggregates a brand's checkout-time [CalculatedTaxItem]s into per-cart-item totals (for taxes
 * computed per line item, e.g. US consumable sales tax) plus a brand-level shipping-tax total
 * (shipping tax is computed on the aggregated shipping cost and is not attributable to one item).
 * Amounts are in the retailer's currency, as produced by the tax services.
 */
internal object CartItemTaxTotalsResolver {
    fun resolve(
        taxItems: List<CalculatedTaxItem>,
        retailerCurrency: CurrencyUnit,
    ): BrandCartItemTaxTotals {
        val applicableTaxItems = taxItems.asSequence().filterNot { it.informationalOnly }

        val taxTotalByCartItemToken = applicableTaxItems
            .filter { it.taxableItemType == TaxableItemType.ORDER_ITEM }
            .mapNotNull { taxItem -> taxItem.cartItemToken?.let { it to taxItem.amount } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, amounts) -> amounts.sumOrZeroOf(retailerCurrency) }

        val shippingTaxTotal = applicableTaxItems
            .filter { it.taxableItemType == TaxableItemType.SHIPPING }
            .map { it.amount }
            .toList()
            .takeIf { it.isNotEmpty() }
            ?.sumOrZeroOf(retailerCurrency)

        return BrandCartItemTaxTotals(
            taxTotalByCartItemToken = taxTotalByCartItemToken,
            shippingTaxTotal = shippingTaxTotal,
        )
    }
}
