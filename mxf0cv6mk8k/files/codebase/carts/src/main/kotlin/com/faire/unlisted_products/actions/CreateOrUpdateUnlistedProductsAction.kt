package com.faire.unlisted_products.actions

import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsRequest
import com.faire.carts.proto.CreateOrUpdateUnlistedProductsResponse
import com.faire.carts.v2.CartAuthChecker
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.unlisted_products.UnlistedProductsService
import com.faire.unlisted_products.validate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class CreateOrUpdateUnlistedProductsAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val cartAuthChecker: CartAuthChecker,
) : WebAction {

    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Post("/api/unlisted-products")
    @LogRequest
    fun createOrUpdateUnlistedProducts(
        @RequestBody request: CreateOrUpdateUnlistedProductsRequest,
    ): CreateOrUpdateUnlistedProductsResponse {
        verifyRequest(request)

        val createdUnlistedProducts = unlistedProductsService
            .createOrUpdateUnlistedProducts(
                cartToken = request.cartToken!!.toToken(),
                brandToken = request.brandToken!!.toToken(),
                unlistedProducts = request.unlistedProducts,
            )

        return CreateOrUpdateUnlistedProductsResponse(createdUnlistedProducts)
    }

    private fun verifyRequest(request: CreateOrUpdateUnlistedProductsRequest) {
        requireAuth(sessionDataProvider.getOrThrow().isRetailer)
        requireRequest(request.cartToken != null) { "cart_token must not be null" }
        cartAuthChecker.assertCartAccess(request.cartToken!!.toToken())
        requireRequest(request.brandToken != null) { "brand_token must not be null" }
        requireRequest(request.unlistedProducts.all { it.cartToken == request.cartToken }) {
            "All cart_token in request.unlisted_products must be the same as request.cart_token"
        }
        requireRequest(request.unlistedProducts.all { it.brandToken == request.brandToken }) {
            "All brand_token in request.unlisted_products must be the same as request.brand_token"
        }
        requireRequest(
            request.unlistedProducts.all { it.retailerToken == sessionDataProvider.getOrThrow().retailerToken!!.id },
        ) {
            "All retailer_token in request.unlisted_products must be the same as retailer.token in the session"
        }
        request.unlistedProducts.forEach { it.validate(settings, sessionDataProvider.getOrThrow()) }
    }
}
