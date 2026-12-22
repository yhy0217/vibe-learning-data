package com.faire.carts.cart_markdown

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.toJodaMoney
import com.faire.localization.MoneyFormatter
import com.faire.proto.data.FaireMoney
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.CartItemPriceDropData
import com.faire.vendor.braze.client_data.CartItemPriceDropItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CartItemPriceDropEventParameters(
    val retailerToken: Token<RETAILER>,
    val brandName: String,
    val items: List<CartItemPriceDropEventItem>,
) : BrazeEventParameters

/**
 * One dropped cart item of the event's brand. [savings] is per unit and already in the retailer's currency;
 * [cartAddPrice] is the per-unit price when the item was added to the cart, in the price row's currency.
 */
internal data class CartItemPriceDropEventItem(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val cartAddPrice: FaireMoney,
    val savings: FaireMoney,
)

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartItemPriceDropBrazeEventSender @Inject constructor(
    private val moneyFormatter: MoneyFormatter,
) : BrazeEventSender<CartItemPriceDropEventParameters>() {
    override fun compile(eventParameters: CartItemPriceDropEventParameters): BrazeCompilationResult {
        if (eventParameters.items.isEmpty()) {
            return BrazeCompilationResult.Skip("No dropped cart items for retailer ${eventParameters.retailerToken}")
        }

        return BrazeCompilationResult.Success(
            BrazeEventProperties(
                cartItemPriceDropData = CartItemPriceDropData(
                    brandName = eventParameters.brandName,
                    items = eventParameters.items.map { it.toBrazeItem() },
                ),
            ),
        )
    }

    private fun CartItemPriceDropEventItem.toBrazeItem(): CartItemPriceDropItem {
        val cartAddPrice = cartAddPrice.toJodaMoney()
        return CartItemPriceDropItem(
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            cartAddPriceCents = cartAddPrice.amountMinorLong,
            cartAddPriceCurrency = cartAddPrice.currencyUnit.code,
            formattedSavings = moneyFormatter.format(savings),
        )
    }
}
