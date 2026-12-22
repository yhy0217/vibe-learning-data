package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.SkipItemsMissingProductData
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.protos.productOptionToken
import com.faire.core.protos.productToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductDataPartitionProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        @SkipItemsMissingProductData skipItemsMissingProductData: Boolean,
    ): ProductDataPartition = partitionByProductData(
        cartItemsWithoutProductFields = cartItemsWithoutProductFields,
        cartProducts = cartProducts,
        cartProductOptions = cartProductOptions,
        skipItemsMissingProductData = skipItemsMissingProductData,
    )
}

internal data class ProductDataPartition(
    val itemsWithProductData: List<CartItemWithoutProductFields>,
    val itemsMissingProductData: List<CartItemWithoutProductFields>,
)

/**
 * Splits [cartItemsWithoutProductFields], keeping their order, into the lines whose product is in [cartProducts] and
 * whose option is in [cartProductOptions], and the lines that miss either. When [skipItemsMissingProductData] is
 * false, every line is kept and none is reported missing.
 */
internal fun partitionByProductData(
    cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    skipItemsMissingProductData: Boolean,
): ProductDataPartition {
    if (!skipItemsMissingProductData) {
        return ProductDataPartition(
            itemsWithProductData = cartItemsWithoutProductFields,
            itemsMissingProductData = listOf(),
        )
    }
    val (itemsWithProductData, itemsMissingProductData) = cartItemsWithoutProductFields.partition {
        it.productToken in cartProducts && it.productOptionToken in cartProductOptions
    }
    return ProductDataPartition(
        itemsWithProductData = itemsWithProductData,
        itemsMissingProductData = itemsMissingProductData,
    )
}
