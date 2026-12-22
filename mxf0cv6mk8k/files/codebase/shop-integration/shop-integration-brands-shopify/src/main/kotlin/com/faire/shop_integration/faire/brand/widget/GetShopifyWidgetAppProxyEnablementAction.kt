package com.faire.shop_integration.faire.brand.widget

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetShopifyWidgetAppProxyEnablementResponse
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class GetShopifyWidgetAppProxyEnablementAction @Inject constructor(
    private val faireDirectShopifyWidgetSettingService: FaireDirectShopifyWidgetSettingService,
) : WebAction {
    @Get("$API_BRAND_PATH/{brand_token}/widget/app_proxy_enabled")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun appProxyEnabled(
        @PathParam("brand_token") brandToken: Token<TokenType.BRAND>,
    ): GetShopifyWidgetAppProxyEnablementResponse {
        val appProxyEnabled = faireDirectShopifyWidgetSettingService.getAppProxyEnabledSetting(brandToken) == true
        return GetShopifyWidgetAppProxyEnablementResponse(isEnabled = appProxyEnabled)
    }
}
