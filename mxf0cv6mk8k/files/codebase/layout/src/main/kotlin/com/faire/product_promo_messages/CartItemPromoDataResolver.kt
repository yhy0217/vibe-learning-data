package com.faire.product_promo_messages

import com.faire.brand.promos.CartItemData
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.product_promo_messages.metrics.CartItemPromoDataSkippedMetric

private val logger = Logger.getLogger(ProductArea.BRAND_PROMOS)
private val slowLogger = SlowLogger(logger)

internal object CartItemPromoDataResolver {
    fun toCartItemData(cartItem: CartItemPromoDetail): CartItemData? {
        val quantity = cartItem.quantity
        val priceCents = cartItem.priceCents
        val currency = cartItem.currency
        val testerPrice = if (cartItem.includesTester == true) {
            val testerPriceCents = cartItem.testerPriceCents
            val testerPriceCurrency = cartItem.testerPriceCurrency
            if (testerPriceCents != null && testerPriceCurrency != null) {
                moneyOf(testerPriceCents, testerPriceCurrency)
            } else {
                recordIncompleteCartItem(cartItem)
                return null
            }
        } else {
            null
        }

        if (quantity == null || priceCents == null || currency == null) {
            recordIncompleteCartItem(cartItem)
            return null
        }

        return CartItemData(
            token = cartItem.cartItemToken,
            productToken = cartItem.productToken,
            itemPrice = moneyOf(priceCents, currency),
            testerPrice = testerPrice,
            quantity = quantity,
        )
    }

    private fun recordIncompleteCartItem(cartItem: CartItemPromoDetail) {
        val missingFields = buildList {
            if (cartItem.quantity == null) add("quantity")
            if (cartItem.priceCents == null) add("priceCents")
            if (cartItem.currency == null) add("currency")
            if (cartItem.includesTester == true) {
                if (cartItem.testerPriceCents == null) add("testerPriceCents")
                if (cartItem.testerPriceCurrency == null) add("testerPriceCurrency")
            }
        }
        CartItemPromoDataSkippedMetric.increment()
        slowLogger.warn(
            key = "layout-promo-incomplete-cart-item",
            messageSupplier = { "Skipping replicated cart item missing projected price or quantity fields" },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    "cartItemToken" to cartItem.cartItemToken.id,
                    "productToken" to cartItem.productToken.id,
                    "missingFields" to missingFields,
                )
            },
        )
    }
}
