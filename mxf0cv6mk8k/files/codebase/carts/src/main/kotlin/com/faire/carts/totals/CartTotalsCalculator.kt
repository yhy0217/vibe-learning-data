package com.faire.carts.totals

import com.faire.carts.persistence.CartItemForCartTotals
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartTotalsCalculator @Inject constructor(
    private val moneyChanger: MoneyChanger,
) {

    fun computeCartTotal(
        cartItemPricingRows: List<CartItemForCartTotals>,
        brandTokenToShopCurrency: Map<Token<BRAND>, CurrencyUnit>,
        requestCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        useBrandCurrencies: Boolean,
    ): CartTotalResult {
        val totalAmount = cartItemPricingRows
            .map { it.toTotalItemPrice() }
            .sumByFaireMoney(requestCurrency) { itemTotal ->
                moneyChanger.convert(itemTotal, requestCurrency)
            }

        val maxItemAmount = cartItemPricingRows
            .map { moneyChanger.convert(it.toSingleItemPrice(), requestCurrency) }
            .maxByOrNull { it.amountCents!! }
            ?: moneyOf(0, requestCurrency)

        val totalsByBrand = cartItemPricingRows.groupBy { it.brandToken }
            .mapValues { (brandToken, itemsForBrand) ->
                val currencyToUse = if (useBrandCurrencies) {
                    brandTokenToShopCurrency.getValue(brandToken)
                } else {
                    requestCurrency
                }
                itemsForBrand.sumByFaireMoney(currencyToUse) { cartItemPricingRow ->
                    moneyChanger.convertCartItemTotalPrice(
                        cartItemPricingRow.toCartItemForTotalPriceConversion(retailerCurrency),
                        currencyToUse,
                    )
                }
            }
            .mapKeys { it.key.id }

        return CartTotalResult(
            amount = totalAmount,
            maxItemAmount = maxItemAmount,
            totalsByBrand = totalsByBrand,
        )
    }

    fun computeBrandCartAmounts(
        cartItemPricingRows: List<CartItemForCartTotals>,
        brandTokenToShopCurrency: Map<Token<BRAND>, CurrencyUnit>,
        requestCurrency: CurrencyUnit,
        retailerCurrency: CurrencyUnit,
        useBrandCurrencies: Boolean,
    ): Map<String, GetBrandCartAmountsResponse.BrandCartAmounts> {
        return cartItemPricingRows.groupBy { it.brandToken }
            .mapValues { (brandToken, itemsForBrand) ->
                val currencyToUse = if (useBrandCurrencies) {
                    brandTokenToShopCurrency.getValue(brandToken)
                } else {
                    requestCurrency
                }
                GetBrandCartAmountsResponse.BrandCartAmounts(
                    amount = itemsForBrand.sumByFaireMoney(currencyToUse) { cartItemPricingRow ->
                        moneyChanger.convertCartItemTotalPrice(
                            cartItemPricingRow.toCartItemForTotalPriceConversion(retailerCurrency),
                            currencyToUse,
                        )
                    },
                    maxItemAmount = itemsForBrand
                        .map { moneyChanger.convert(it.toSingleItemPrice(), currencyToUse) }
                        .maxByOrNull { it.amountCents!! }
                        ?: moneyOf(0, currencyToUse),
                )
            }
            .mapKeys { it.key.id }
    }

    internal data class CartTotalResult(
        val amount: FaireMoney,
        val maxItemAmount: FaireMoney,
        val totalsByBrand: Map<String, FaireMoney>,
    )
}
