package com.faire.carts.v2

import com.faire.carts.CartItemCustomizationKey
import com.faire.carts.CartItemGroupKey
import com.faire.carts.CartItemIndividualOrMergedPrepackKey
import com.faire.carts.CartItemIndividualOrMergedPrepackKey.CartItemIndividualKey
import com.faire.carts.CartItemIndividualOrMergedPrepackKey.CartItemMergedPrepackKey
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.sortedCanonically
import com.faire.carts.toCartItemCustomizationKey
import com.faire.carts.v2.ValidatedIncrementItem.CustomizationData
import com.faire.carts.v2.ValidatedIncrementItem.IncrementIndividualItem
import com.faire.carts.v2.ValidatedIncrementItem.IncrementPrepackItem
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.CartItem

/**
 * [styleKey] comes from [com.faire.carts.CartItemGroupKeyFactory] rather than off [productOption], so that
 * every caller grouping these items agrees on what a style is.
 */
internal fun CartItem.createCartItemGroupKey(
    productOption: CartProductOptionForCartRetrieval,
    styleKey: String?,
): CartItemGroupKey {
    return CartItemGroupKey(
        productToken = productToken!!.toToken(),
        styleKey = styleKey,
        cartItemCustomizationKeys = customizations.map { it.toCartItemCustomizationKey() }.sortedCanonically(),
        shippingWindow = ShippingWindow.from(productOption.expectedShipDate, productOption.expectedShipWindowDays),
    )
}

internal fun DbCartItem.getCartItemUniqueKey(): CartItemIndividualOrMergedPrepackKey {
    val cartItemCustomizationKeys = customizations.map { cust ->
        CartItemCustomizationKey(
            customizationValue = cust.value,
            productCustomizationToken = cust.productCustomizationToken,
            fileToken = cust.fileToken,
            allowedValueToken = cust.allowedValueToken,
        )
    }.sortedCanonically()
    return if (productCollectionToken != null) {
        CartItemMergedPrepackKey(
            productCollectionToken = productCollectionToken!!,
            cartItemCustomizationKeys = cartItemCustomizationKeys,
        )
    } else {
        CartItemIndividualKey(
            productOptionToken = productOptionToken,
            cartItemCustomizationKeys = cartItemCustomizationKeys,
        )
    }
}

fun ValidatedIncrementItem.getCartItemUniqueKey(): CartItemIndividualOrMergedPrepackKey {
    return when (this) {
        is IncrementIndividualItem -> {
            CartItemIndividualKey(
                productOptionToken = productOptionToken,
                cartItemCustomizationKeys = buildCustomizationKeysFromCustomizationData(customizationData),
            )
        }
        is IncrementPrepackItem -> {
            CartItemMergedPrepackKey(
                productCollectionToken = productCollectionToken,
                cartItemCustomizationKeys = buildCustomizationKeysFromCustomizationData(customizationData),
            )
        }
    }
}

private fun buildCustomizationKeysFromCustomizationData(
    customizationData: List<CustomizationData>,
): List<CartItemCustomizationKey> {
    return customizationData.map { customization ->
        CartItemCustomizationKey(
            customizationValue = customization.value,
            productCustomizationToken = customization.productCustomizationToken,
            fileToken = customization.fileToken,
            allowedValueToken = customization.allowedValueToken,
        )
    }.sortedCanonically()
}
