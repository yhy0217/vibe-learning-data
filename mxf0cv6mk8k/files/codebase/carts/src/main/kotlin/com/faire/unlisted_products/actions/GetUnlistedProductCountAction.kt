package com.faire.unlisted_products.actions

import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.carts.proto.CartsServiceGetUnlistedProductCountBlockingServer
import com.faire.carts.proto.GetUnlistedProductCountRequest
import com.faire.carts.proto.GetUnlistedProductCountResponse
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import com.faire.unlisted_products.UnlistedProductsService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class GetUnlistedProductCountAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
) : WebAction, CartsServiceGetUnlistedProductCountBlockingServer {

    @BackendAccess
    @LogRequest
    override fun GetUnlistedProductCount(request: GetUnlistedProductCountRequest): GetUnlistedProductCountResponse {
        requireRequestNotNullOrEmpty(request.brandOrderTokens) {
            "brandOrderTokens must be provided"
        }

        return GetUnlistedProductCountResponse(
            unlistedProductsService.getUnlistedProductCount(
                brandOrderTokens = request.brandOrderTokens.map { it.toToken() },
                states = request.states,
            ).mapKeys { it.key.id },
        )
    }
}
