package com.faire.unlisted_products.actions

import com.faire.api.requireAuth
import com.faire.carts.proto.RejectUnlistedProductsRequest
import com.faire.carts.proto.RejectUnlistedProductsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.unlisted_products.UnlistedProductsService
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
internal class RejectUnlistedProductsAction @Inject constructor(
    private val unlistedProductsService: UnlistedProductsService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @Post("/api/unlisted-products/reject")
    @LogRequest
    fun rejectUnlistedProducts(
        @RequestBody request: RejectUnlistedProductsRequest,
    ): RejectUnlistedProductsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        requireAuth(request.unlistedProducts.all { sessionData.isUserOf(it.brandToken!!.toToken<BRAND>()) })

        return RejectUnlistedProductsResponse(
            unlistedProducts = unlistedProductsService.rejectUnlistedProducts(request.unlistedProducts),
        )
    }
}
