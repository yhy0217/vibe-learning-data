package com.faire.carts.producers

import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator.DataLoader.ProductBasedCollectionForDisplayValidation
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemDisplayProductProducer @Inject constructor(
    private val freeDisplayValidatorDataLoader: FreeDisplayCartItemsBulkValidator.DataLoader,
) : Producer {
    @Produces
    fun produces(
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): Map<Token<PRODUCT>, ProductBasedCollectionForDisplayValidation> {
        val displayProductTokens = cartProducts.values.asSequence()
            .filter { it.merchandisingType == DISPLAY }
            .map { it.token }
            .toList()

        return freeDisplayValidatorDataLoader.getProductBasedCollectionsForDisplayProducts(displayProductTokens)
    }
}
