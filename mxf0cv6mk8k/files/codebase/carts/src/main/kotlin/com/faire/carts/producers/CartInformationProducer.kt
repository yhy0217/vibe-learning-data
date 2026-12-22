package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.AugmentedBrandCarts
import com.faire.carts.producers.qualifiers.InsiderNuxToastMessages
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartV2
import com.faire.proto.data.InformationMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@Dependency(VisitFeaturedCartItemUpdatesProducer::class)
internal class CartInformationProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @AugmentedBrandCarts brandCartsV2: List<BrandCartV2>,
        cartStats: CartV2.CartStats?,
        validatedGetCartRequest: ValidatedGetCartRequest,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @InsiderNuxToastMessages nuxToastMessagesByBrand: Map<Token<TokenType.BRAND>, InformationMessage>,
        updatedShipmentGroupsByBrand: Map<Token<TokenType.BRAND>, UpdatedShipmentGroup>,
        visitFeaturedCartItemUpdates: VisitFeaturedCartItemUpdates,
    ): CartInformation {
        return CartInformation(
            brandCartsV2 = brandCartsV2,
            cartStats = cartStats,
            cartToken = validatedGetCartRequest.cartToken,
            nextCursor = paginatedBrandCartsData.nextCursor,
            nuxToastMessagesByBrand = nuxToastMessagesByBrand,
            updatedShipmentGroupsByBrand = updatedShipmentGroupsByBrand,
            visitFeaturedCartItemUpdates = visitFeaturedCartItemUpdates,
        )
    }

    internal data class CartInformation(
        val brandCartsV2: List<BrandCartV2>,
        val cartStats: CartV2.CartStats?,
        val cartToken: Token<TokenType.CART>,
        val nextCursor: String?,
        val nuxToastMessagesByBrand: Map<Token<TokenType.BRAND>, InformationMessage> = mapOf(),
        val updatedShipmentGroupsByBrand: Map<Token<TokenType.BRAND>, UpdatedShipmentGroup> = mapOf(),
        val visitFeaturedCartItemUpdates: VisitFeaturedCartItemUpdates = VisitFeaturedCartItemUpdates(mapOf()),
    ) {
        fun toCartV2(): CartV2 {
            return CartV2(
                token = cartToken.id,
                brandCarts = brandCartsV2,
                cartStats = cartStats,
                cursor = nextCursor,
            )
        }
    }
}
