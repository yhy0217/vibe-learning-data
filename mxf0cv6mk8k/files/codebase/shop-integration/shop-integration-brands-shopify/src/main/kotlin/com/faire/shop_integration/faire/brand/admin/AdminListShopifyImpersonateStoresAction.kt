package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.AdminListShopifyImpersonateStoresResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminListShopifyImpersonateStoresAction @Inject constructor(
    private val accessChecker: ShopifyImpersonationAccessChecker,
    private val storesResolver: ShopifyImpersonateStoresResolver,
) : WebAction {
    @Get("$BRAND_ADMIN_URL_ROOT/{brand_token}/shopify-impersonate-stores")
    @EndpointPriority(Priority.LOW)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    fun handle(
        @PathParam("brand_token") brandToken: Token<BRAND>,
    ): AdminListShopifyImpersonateStoresResponse {
        accessChecker.requireAccess()

        return AdminListShopifyImpersonateStoresResponse(stores = storesResolver.resolve(brandToken))
    }
}
