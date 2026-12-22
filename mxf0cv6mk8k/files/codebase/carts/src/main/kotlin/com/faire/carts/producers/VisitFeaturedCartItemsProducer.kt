package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.producers.qualifiers.CheckoutableBrandCarts
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.VisitFeaturedCartItemCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class VisitFeaturedCartItems(
    val cartItemTokenByBrand: Map<Token<BRAND>, Token<CART_ITEM>>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemsProducer @Inject constructor(
    private val visitFeaturedCartItemCache: VisitFeaturedCartItemCache,
) : Producer {
    @Produces
    fun produces(
        @CheckoutableBrandCarts brandCarts: List<BrandCart>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        validatedGetCartRequest: ValidatedGetCartRequest,
        sessionData: SessionData,
    ): VisitFeaturedCartItems {
        if (validatedGetCartRequest.retrievalParams is FetchAfterCartUpdateParams) return VisitFeaturedCartItems(mapOf())

        val brandTokenByBrandCart = brandCarts
            .filter { brandCart -> brandStatsByBrandToken[brandCart.brandToken!!.toToken()]?.hasMultipleShipments() == true }
            .associate { it.token!!.toToken<BRAND_CART>() to it.brandToken!!.toToken<BRAND>() }
        val cartItemTokenByBrandCart = visitFeaturedCartItemCache.get(sessionData, brandTokenByBrandCart.keys)
        return VisitFeaturedCartItems(
            cartItemTokenByBrand = cartItemTokenByBrandCart.mapKeys { (brandCartToken, _) ->
                brandTokenByBrandCart.getValue(brandCartToken)
            },
        )
    }
}
