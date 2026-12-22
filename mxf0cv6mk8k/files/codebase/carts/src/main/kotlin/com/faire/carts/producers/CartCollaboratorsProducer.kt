package com.faire.carts.producers

import com.faire.carts.BrandCartCollaborator
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.ShouldReturnCollaboratorsInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartCollaboratorsProducer @Inject internal constructor(
    private val brandCartCollaboratorLoader: BrandCartCollaboratorLoader,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @ShouldReturnCollaboratorsInfo shouldReturnCollaboratorsInfo: Boolean,
    ): Map<Token<BRAND_CART>, List<BrandCartCollaborator>> {
        if (!shouldReturnCollaboratorsInfo || paginatedBrandCartsData.brandCarts.isEmpty()) return mapOf()
        return brandCartCollaboratorLoader.loadCartCollaboratorsByBrandCartToken(
            cartToken = validatedGetCartRequest.cartToken,
            brandCartTokens = paginatedBrandCartsData.brandCarts.mapNotNull { it.brandCart?.token?.toToken() },
        )
    }
}
