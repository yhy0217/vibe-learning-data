package com.faire.carts.persistence

import com.faire.carts.CartItemForTotalPriceConversion
import com.faire.carts.availability.CartItemAvailabilityFilterInput
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit

/**
 * Minimal per-cart-item pricing fields for GetCartTotal / GetBrandCartAmounts without loading full [DbCartItem] or wire protos.
 */
@YawnProjection
internal data class CartItemForCartTotals(
    override val cartItemToken: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    override val productToken: Token<PRODUCT>,
    override val productOptionToken: Token<PRODUCT_OPTION>,
    override val productCollectionToken: Token<PREPACK>?,
    val priceCents: Long,
    val currency: CurrencyUnit,
    val quantity: Long,
    val includesTester: Boolean,
    val testerPriceCents: Long?,
) : CartItemAvailabilityFilterInput {
    fun toCartItemForTotalPriceConversion(retailerCurrency: CurrencyUnit): CartItemForTotalPriceConversion {
        return CartItemForTotalPriceConversion(
            price = moneyOf(priceCents, currency),
            quantity = quantity,
            includesTester = includesTester,
            testerPrice = moneyOf(testerPriceCents?.takeIf { includesTester } ?: 0, retailerCurrency),
        )
    }

    /** Same cents semantics as [com.faire.proto.data.CartItem.totalPrice] for this cart item. */
    fun toTotalItemPrice(): FaireMoney {
        val testerPart = (testerPriceCents?.takeIf { includesTester } ?: 0)
        return moneyOf(priceCents * quantity + testerPart, currency)
    }

    fun toSingleItemPrice(): FaireMoney {
        return moneyOf(priceCents, currency)
    }
}
