package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.carts.proto.CartsServiceGetBrandCartsCollaboratorsBlockingServer
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART_COLLABORATION
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.carts.GetBrandCartsCollaboratorsRequest
import com.faire.proto.carts.GetBrandCartsCollaboratorsResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART_COLLABORATION)
@OpenForTesting
internal class GetBrandCartsCollaboratorsAction @Inject constructor(
    private val brandCartCollaboratorLoader: BrandCartCollaboratorLoader,
) : WebAction, CartsServiceGetBrandCartsCollaboratorsBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetBrandCartsCollaborators(
        request: GetBrandCartsCollaboratorsRequest,
    ): GetBrandCartsCollaboratorsResponse {
        val cartToken = request.cartToken ?: throw badRequest("cartToken is required")
        val brandTokens = request.brandTokens

        if (brandTokens.isEmpty()) throw badRequest("brandTokens is required")

        val brandCartCollaborators = brandCartCollaboratorLoader.loadCartCollaborators(
            brandTokens = brandTokens.map { it.toToken() },
            cartToken = cartToken.toToken(),
        ).groupBy { it.brandCartToken }

        return GetBrandCartsCollaboratorsResponse(
            cartCollaboratorsByBrandCartToken = brandCartCollaborators.map { (brandCartToken, collaborators) ->
                GetBrandCartsCollaboratorsResponse.CartCollaboratorByBrandCartToken(
                    brandCartToken = brandCartToken.id,
                    collaborators = collaborators.map { it.toCartCollaboratorProto() },
                )
            },
        )
    }
}
