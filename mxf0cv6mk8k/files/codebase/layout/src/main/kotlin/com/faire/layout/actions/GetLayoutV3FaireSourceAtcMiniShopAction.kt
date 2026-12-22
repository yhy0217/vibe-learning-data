package com.faire.layout.actions

import com.faire.api.ApiException
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopLayoutCompiler
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.GetFaireSourceAtcMiniShopResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Endpoint for the Faire Source ATC Mini Shop modal.
 *
 * This modal displays product recommendations anchored to provided product tokens and excludes carted products
 */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceAtcMiniShopAction @Inject constructor(
    private val layoutCompiler: FaireSourceAtcMiniShopLayoutCompiler,
) : WebAction {

    @Post("/api/v3/layout/faire-source/atc-mini-shop")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @LogRequest
    fun getFaireSourceAtcMiniShop(
        @RequestBody request: GetFaireSourceAtcMiniShopRequest,
    ): GetFaireSourceAtcMiniShopResponse {
        if (request.productTokens.isEmpty()) {
            throw ApiException.badRequest("No product tokens provided")
        }

        val viewLayout = layoutCompiler.getSDUIPage(
            identifier = request.productTokens.first(),
            request = request,
        )

        return GetFaireSourceAtcMiniShopResponse(
            viewLayout = viewLayout,
        )
    }
}
