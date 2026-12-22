package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.web.exception.EmptyResponseException
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.ShopifyImpersonateTokenRequest
import com.faire.shop_integration.ShopifyImpersonateTokenResponse
import com.faire.shop_integration.faire.brand.admin.ShopifyImpersonationService.MintedSession
import com.faire.shop_integration.faire.brand.admin.ShopifyImpersonationService.SessionEnded
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminShopifyImpersonateTokenAction @Inject constructor(
    private val impersonationService: ShopifyImpersonationService,
) : WebAction {
    @Post("$BRAND_ADMIN_URL_ROOT/{brand_token}/shopify-impersonate-token")
    @EndpointPriority(Priority.LOW)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @DoNotLogRequest
    fun handle(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @RequestBody request: ShopifyImpersonateTokenRequest,
    ): ShopifyImpersonateTokenResponse {
        val outcome = impersonationService.execute(
            ShopifyImpersonationService.SessionRequest(
                action = request.action,
                brandToken = brandToken,
                presentedToken = request.token,
                requestedWriteMode = request.writeMode,
                requestedPosLinkId = request.posLinkId,
            ),
        )
        return when (outcome) {
            is MintedSession -> ShopifyImpersonateTokenResponse(
                token = outcome.token,
                writeMode = outcome.writeMode,
                sid = outcome.sid,
                expiresAtMillis = outcome.expiresAtMillis,
            )
            SessionEnded -> throw EmptyResponseException()
        }
    }
}
