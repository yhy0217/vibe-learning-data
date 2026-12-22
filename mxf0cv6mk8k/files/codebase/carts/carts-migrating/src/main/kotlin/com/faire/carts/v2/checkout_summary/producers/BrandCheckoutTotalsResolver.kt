package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.sumOrNull
import com.faire.core.money.unaryMinus
import com.faire.core.protos.strictSingleCatalogBrandFundedPromoOrNull
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData.CartItemTaxTotal
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

data class BrandCheckoutTotals(
    val estimatedShippingTotal: FaireMoney?,
    val discountTotal: FaireMoney?,
    val brandPromo: BrandPromo?,
    val brandPromos: List<BrandPromo>,
    val cartItemTaxTotals: List<CartItemTaxTotal>,
    val shippingTaxTotal: FaireMoney?,
)

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class BrandCheckoutTotalsResolver @Inject internal constructor(
    private val moneyChanger: MoneyChanger,
) {
    fun resolve(
        calculatedBrandOrdersGroup: CalculatedBrandOrdersGroup,
        retailerCurrency: CurrencyUnit,
        displayCurrency: CurrencyUnit,
    ): BrandCheckoutTotals {
        val discount = calculatedBrandOrdersGroup.brandOrders.asSequence()
            .flatMap { it.evaluatedOrderLevelDiscounts }
            .filter { it.isAmountBased() }
            .map { it.retailerAmount }
            .toList()
            .sumOrNull()

        val allHaveFreeShipping = calculatedBrandOrdersGroup.brandOrders.all { it.freeShippingReason != null }
        val estimatedShippingTotal = if (!allHaveFreeShipping) {
            calculatedBrandOrdersGroup.rawTotalShippingEstimateExpectedCost()
                ?.let { moneyChanger.convert(it, displayCurrency) }
        } else {
            moneyOf(0, displayCurrency)
        }

        val cartItemTaxTotals = CartItemTaxTotalsResolver.resolve(
            taxItems = calculatedBrandOrdersGroup.brandOrders.flatMap { it.taxItems },
            retailerCurrency = retailerCurrency,
        )

        return BrandCheckoutTotals(
            estimatedShippingTotal = estimatedShippingTotal,
            discountTotal = discount?.let { -moneyChanger.convert(it, displayCurrency) },
            brandPromo = calculatedBrandOrdersGroup.appliedBrandPromos.strictSingleCatalogBrandFundedPromoOrNull(),
            brandPromos = calculatedBrandOrdersGroup.appliedBrandPromos,
            cartItemTaxTotals = cartItemTaxTotals.taxTotalByCartItemToken.map { (cartItemToken, taxTotal) ->
                CartItemTaxTotal(
                    cartItemToken = cartItemToken.id,
                    taxTotal = moneyChanger.convert(taxTotal, displayCurrency),
                )
            },
            shippingTaxTotal = cartItemTaxTotals.shippingTaxTotal?.let { moneyChanger.convert(it, displayCurrency) },
        )
    }
}
