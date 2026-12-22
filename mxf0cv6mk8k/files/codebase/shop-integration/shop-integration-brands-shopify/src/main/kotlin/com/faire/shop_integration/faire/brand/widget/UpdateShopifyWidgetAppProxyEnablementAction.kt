package com.faire.shop_integration.faire.brand.widget

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementRequest
import com.faire.shop_integration.UpdateShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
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
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class UpdateShopifyWidgetAppProxyEnablementAction @Inject constructor(
    private val faireDirectShopifyWidgetSettingService: FaireDirectShopifyWidgetSettingService,
) : WebAction {
    @Post("$API_BRAND_PATH/{brand_token}/widget/update_app_proxy_preferences")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun updateAppProxyPreferences(
        @RequestBody request: UpdateShopifyWidgetAppProxyEnablementRequest,
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
    ): UpdateShopifyWidgetAppProxyEnablementResponse {
        faireDirectShopifyWidgetSettingService.createOrUpdateFaireDirectShopifyWidgetSettings(
            brandToken = brandToken,
            appProxyEnabled = request.enabled ?: false,
        )
        return UpdateShopifyWidgetAppProxyEnablementResponse(true)
    }
}
