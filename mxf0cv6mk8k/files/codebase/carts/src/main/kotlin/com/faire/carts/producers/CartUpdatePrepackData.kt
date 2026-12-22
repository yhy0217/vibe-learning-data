package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.product.prepacks.PrepackPurchasabilityResolver

internal data class CartUpdatePrepackData(
    val prepacks: List<CartUpdatePrepack>,
    val enableOpenSizingForUnpublishedPrePacksByProductToken: Map<Token<PRODUCT>, Boolean>,
)

internal data class CartUpdatePrepack(
    val token: Token<PREPACK>,
    val isPublished: Boolean,
    val isSellable: Boolean,
    val description: String?,
    val activeItems: List<CartUpdatePrepackItem>,
)

internal data class CartUpdatePrepackItem(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantity: Long,
    val isProductOptionPublished: Boolean,
)

internal fun List<CartUpdatePrepack>.addedUnsellableOnlyCartItems(
    cartItems: List<UpdateRequestCartItem>,
): List<UpdateRequestCartItem> {
    val unsellableOnlyOptionTokens = PrepackPurchasabilityResolver.computeUnsellableOnlyOptionTokens(
        sellableOptionTokens = filter { it.isSellable }
            .flatMap { it.activeItems }
            .mapToSet { it.productOptionToken.id },
        prepackOptionTokens = flatMap { it.activeItems }.mapToSet { it.productOptionToken.id },
    )
    return cartItems.filter { it.quantity > 0L && it.productOptionToken.id in unsellableOnlyOptionTokens }
}
