package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.producers.qualifiers.EditedCartItemTokens
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class VisitFeaturedCartItemUpdates(
    val cartItemTokenByBrandCart: Map<Token<BRAND_CART>, Token<CART_ITEM>?>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemUpdatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        minimumFieldsByBrandToken: Map<Token<BRAND>, BrandCartMinimumFields>,
        @EditedCartItemTokens editedCartItemTokens: Set<Token<CART_ITEM>>,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): VisitFeaturedCartItemUpdates {
        if (validatedGetCartRequest.retrievalParams !is FetchAfterCartUpdateParams) return VisitFeaturedCartItemUpdates(mapOf())

        return VisitFeaturedCartItemUpdates(
            cartItemTokenByBrandCart = brandCarts
                .filter { brandCart -> brandStatsByBrandToken[brandCart.brandToken!!.toToken()]?.shipments != null }
                .associate { brandCart ->
                    val featuredShipment = minimumFieldsByBrandToken[brandCart.brandToken!!.toToken()]?.featuredShipment
                    brandCart.token!!.toToken<BRAND_CART>() to featuredShipment?.let { cartItemToRemember(it, editedCartItemTokens) }
                },
        )
    }

    private fun cartItemToRemember(featuredShipment: BrandCartShipment, editedCartItemTokens: Set<Token<CART_ITEM>>): Token<CART_ITEM> {
        return featuredShipment.cartItemTokens.firstOrNull { it in editedCartItemTokens } ?: featuredShipment.cartItemTokens.first()
    }
}
