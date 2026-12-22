package com.faire.carts.update

import com.faire.carts.CartItemForTotalPriceConversion
import com.faire.carts.UpdateCartResultAndLoggingData.BrandData
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapNotNullToSet
import com.faire.core.money.isNonZero
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumOrZeroOf
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
internal class BrandCartDataCalculator @Inject constructor(
    private val moneyChanger: MoneyChanger,
) {
    fun computeInitialSnapshots(
        brandCarts: Map<Token<BRAND>, BrandCartState>,
        cartItems: List<CartItem>,
        displayCurrency: CurrencyUnit,
    ): Map<Token<BRAND>, InitialBrandCartSnapshot> {
        return brandCarts.mapValues { (brandToken, brandCart) ->
            InitialBrandCartSnapshot(
                amountByCartItem = calculateAmountByCartItem(
                    brandCartSavedForLater = brandCart.savedForLater,
                    items = cartItems.filter { it.brandToken == brandToken },
                    displayCurrency = displayCurrency,
                ),
                previouslyLastUpdatedByRetailerAt = brandCart.lastUpdatedByRetailerAt,
            )
        }
    }

    fun buildUpdatedBrandData(
        updatedBrandTokens: Set<Token<BRAND>>,
        brandCarts: Map<Token<BRAND>, BrandCartState>,
        initialSnapshots: Map<Token<BRAND>, InitialBrandCartSnapshot>,
        allCartItems: List<CartItem>,
        updatedCartItemTokensByBrand: Map<Token<BRAND>, Set<Token<CART_ITEM>>>,
        shipmentKeyByCartItem: Map<Token<CART_ITEM>, BrandCartShipmentKey>,
        displayCurrency: CurrencyUnit,
    ): List<BrandData> {
        return updatedBrandTokens.map { brandToken ->
            val brandCart = brandCarts.getValue(brandToken)
            val snapshot = initialSnapshots[brandToken]
            val initialAmountByCartItem = snapshot?.amountByCartItem.orEmpty()

            val amountByCartItem = calculateAmountByCartItem(
                brandCartSavedForLater = brandCart.savedForLater,
                items = allCartItems.filter { it.brandToken == brandToken },
                displayCurrency = displayCurrency,
            )
            val amountTotal = amountByCartItem.values.sumOrZeroOf(displayCurrency)
            val zero = moneyOf(0, displayCurrency)
            val amountAddedByCartItem = (initialAmountByCartItem.keys + amountByCartItem.keys)
                .associateWith { token -> (amountByCartItem[token] ?: zero) - (initialAmountByCartItem[token] ?: zero) }
                .filterValues { it.isNonZero() }

            BrandData(
                brandCartToken = brandCart.brandCartToken,
                brandToken = brandToken,
                amountAdded = amountTotal - initialAmountByCartItem.values.sumOrZeroOf(displayCurrency),
                amountTotal = amountTotal,
                amountAddedByCartItem = amountAddedByCartItem,
                updatedCartItems = updatedCartItemTokensByBrand[brandToken] ?: setOf(),
                previouslyLastUpdatedByRetailerAt = snapshot?.previouslyLastUpdatedByRetailerAt
                    ?: brandCart.lastUpdatedByRetailerAt,
                editedShipmentKeys = amountAddedByCartItem.keys.mapNotNullToSet { shipmentKeyByCartItem[it] },
            )
        }
    }

    private fun calculateAmountByCartItem(
        brandCartSavedForLater: Boolean,
        items: List<CartItem>,
        displayCurrency: CurrencyUnit,
    ): Map<Token<CART_ITEM>, FaireMoney> {
        if (brandCartSavedForLater) {
            return mapOf()
        }

        return items
            .filterNot(CartItem::savedForLater)
            .associate { it.token to moneyChanger.convertCartItemTotalPrice(it.totalPriceConversionData, displayCurrency) }
    }

    data class BrandCartState(
        val brandCartToken: Token<BRAND_CART>,
        val brandToken: Token<BRAND>,
        val savedForLater: Boolean,
        val lastUpdatedByRetailerAt: DateTime?,
    )

    data class CartItem(
        val token: Token<CART_ITEM>,
        val brandToken: Token<BRAND>,
        val savedForLater: Boolean,
        val totalPriceConversionData: CartItemForTotalPriceConversion,
    )

    class InitialBrandCartSnapshot internal constructor(
        internal val amountByCartItem: Map<Token<CART_ITEM>, FaireMoney>,
        internal val previouslyLastUpdatedByRetailerAt: DateTime?,
    )
}
