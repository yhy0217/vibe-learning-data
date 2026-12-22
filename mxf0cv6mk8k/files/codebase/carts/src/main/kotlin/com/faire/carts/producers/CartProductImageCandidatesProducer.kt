package com.faire.carts.producers

import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder
import com.faire.enrichment.products.producers.ProductImageCandidateSetBuilder.ProductImageInputs
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.decision.ProductContentDecisionSurfaces
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds the cart's [ProductImageCandidateSet] from data the graph has already loaded.
 *
 * Must stay free of I/O: the decision node blocks on this one. Option counts are left unset and
 * [CartsBanditMergedProductContentSuggestionsProducer] loads them after the decision.
 */
@Singleton
internal class CartProductImageCandidatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartItems: List<CartItem>,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): ProductImageCandidateSet {
        val cartItemByProductToken = cartItems
            .mapNotNull { item ->
                item.productToken?.toToken<PRODUCT>()?.let { it to item }
            }
            .toMap()
        return ProductImageCandidateSetBuilder.build(
            inputs = cartProducts.map { (productToken, product) ->
                val cartItem = cartItemByProductToken[productToken]
                val productOptionImage = cartItem?.productOptionToken
                    ?.toToken<PRODUCT_OPTION>()
                    ?.let { cartProductOptions[it]?.bestImage }
                ProductImageInputs(
                    productToken = productToken,
                    baselineImage = productOptionImage ?: product.bestImage,
                    images = product.images,
                    impressionId = null,
                )
            },
            surface = ProductContentDecisionSurfaces.CART,
        )
    }
}
