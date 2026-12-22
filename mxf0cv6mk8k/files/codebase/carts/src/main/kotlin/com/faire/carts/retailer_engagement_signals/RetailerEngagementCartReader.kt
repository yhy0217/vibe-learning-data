package com.faire.carts.retailer_engagement_signals

import com.faire.carts.persistence.CartItemQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class RetailerEngagementCartContents(
    val productTokensByBrand: Map<Token<BRAND>, List<Token<PRODUCT>>>,
) {
    val productTokens: Set<Token<PRODUCT>> = productTokensByBrand.values.flatten().toSet()

    val brandTokens: Set<Token<BRAND>>
        get() = productTokensByBrand.keys
}

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementCartReader @Inject constructor(
    private val transactor: Transactor,
) {
    fun getCartContents(cartToken: Token<CART>): RetailerEngagementCartContents {
        val cartItems = transactor.callReplicaReadOnly { session ->
            CartItemQueries.findProductBrandAndAddedToCartAtInCart(session, cartToken)
        }
        return RetailerEngagementCartContents(
            productTokensByBrand = cartItems
                .sortedByDescending { (_, _, addedToCartAt) -> addedToCartAt }
                .groupBy({ (_, brandToken, _) -> brandToken }, { (productToken, _, _) -> productToken })
                .mapValues { (_, productTokens) -> productTokens.distinct() },
        )
    }
}
