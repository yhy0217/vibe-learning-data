package com.faire.unlisted_products.actions

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrEmpty
import com.faire.carts.proto.AssociateUnlistedProductsRequest
import com.faire.carts.proto.AssociateUnlistedProductsRequest.BrandOrderTokenCartTokenPair
import com.faire.carts.proto.AssociateUnlistedProductsResponse
import com.faire.carts.proto.CartsServiceAssociateUnlistedProductsBlockingServer
import com.faire.common.TokenType
import com.faire.common.isValidTokenOf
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
internal class AssociateUnlistedProductsAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
) : WebAction, CartsServiceAssociateUnlistedProductsBlockingServer {
    @BackendAccess
    @LogRequest
    override fun AssociateUnlistedProducts(request: AssociateUnlistedProductsRequest): AssociateUnlistedProductsResponse {
        requireRequestNotNullOrEmpty(request.brandOrderTokenCartTokenPairs) {
            "brandOrderTokenCartTokenPairs must not be empty"
        }

        request.brandOrderTokenCartTokenPairs.validate()

        unlistedProductsService.associateUnlistedProducts(
            associations = request.brandOrderTokenCartTokenPairs,
        )

        return AssociateUnlistedProductsResponse()
    }
}

fun List<BrandOrderTokenCartTokenPair>.validate() {
    requireRequestNotNullOrEmpty(this) { "brandOrderTokenCartTokenPairs must not be empty" }

    for (pair in this) {
        pair.validate()
    }
}

fun BrandOrderTokenCartTokenPair.validate() {
    requireRequestNotNull(brandToken) { "brandToken must be provided" }
    requireRequestNotNull(brandOrderToken) { "brandOrderToken must be provided" }
    requireRequestNotNull(cartToken) { "cartToken must be provided" }

    requireRequest(brandOrderToken.isValidTokenOf(TokenType.BRAND_ORDER)) { "brandOrderToken must be a valid token" }
    requireRequest(cartToken.isValidTokenOf(TokenType.CART)) { "cartToken must be a valid token" }
    requireRequest(brandToken.isValidTokenOf(TokenType.BRAND)) { "brandToken must be a valid token" }
}
