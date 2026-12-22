package com.faire.unlisted_products.actions

import com.faire.api.requireAuth
import com.faire.api.requireRequest
import com.faire.carts.proto.AcceptUnlistedProductsRequest
import com.faire.carts.proto.AcceptUnlistedProductsResponse
import com.faire.common.TokenType.BRAND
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
internal class AcceptUnlistedProductsAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : WebAction {

    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Post("/api/unlisted-products/accept")
    @LogRequest
    fun acceptUnlistedProducts(
        @RequestBody request: AcceptUnlistedProductsRequest,
    ): AcceptUnlistedProductsResponse {
        verifyRequest(request)

        val acceptedUnlistedProducts = unlistedProductsService.acceptUnlistedProducts(
            brandToken = request.unlistedProducts.first().brandToken!!.toToken(),
            brandOrderToken = request.unlistedProducts.first().brandOrderToken!!.toToken(),
            unlistedProducts = request.unlistedProducts,
        )

        return AcceptUnlistedProductsResponse(acceptedUnlistedProducts)
    }

    private fun verifyRequest(request: AcceptUnlistedProductsRequest) {
        requireAuth(
            sessionDataProvider.getOrThrow().isUserOf(
                request.unlistedProducts.first().brandToken!!.toToken<BRAND>(),
            ),
        )

        requireRequest(request.unlistedProducts.all { it.token != null }) {
            "All unlisted products must have a token"
        }

        requireRequest(
            request.unlistedProducts.all {
                it.brandToken!!.toToken<BRAND>() == sessionDataProvider.getOrThrow().brandToken!!
            },
        ) {
            "All unlisted products must have the same brand token in session"
        }

        requireRequest(
            request.unlistedProducts.all {
                it.brandOrderToken!! == request.unlistedProducts.first().brandOrderToken
            },
        ) {
            "All unlisted products must have the same brand order token"
        }

        request.unlistedProducts.forEach { it.validate(settings, sessionDataProvider.getOrThrow()) }
    }
}
