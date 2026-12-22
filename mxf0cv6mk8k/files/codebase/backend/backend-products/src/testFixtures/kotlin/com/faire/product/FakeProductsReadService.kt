package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.proto.data.GetProductsPreviewForMessengerResponse
import com.faire.proto.data.LeanProductTile
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

@Singleton
class FakeProductsReadService @Inject constructor() : ProductsReadService, ResettableFake {
    private val productTokensWithoutTile: MutableSet<Token<PRODUCT>> = ConcurrentHashMap.newKeySet()

    fun withoutLeanProductTile(productToken: Token<PRODUCT>) {
        productTokensWithoutTile.add(productToken)
    }

    override fun fetchLeanProductTile(productToken: Token<PRODUCT>): LeanProductTile? {
        if (productToken in productTokensWithoutTile) {
            return null
        }
        return LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id))
    }

    override fun fetchMessengerProductPreviews(
        productTokens: Set<Token<PRODUCT>>,
    ): GetProductsPreviewForMessengerResponse {
        throw UnsupportedOperationException("FakeProductsReadService does not support fetchMessengerProductPreviews")
    }

    override fun reset() {
        productTokensWithoutTile.clear()
    }
}
