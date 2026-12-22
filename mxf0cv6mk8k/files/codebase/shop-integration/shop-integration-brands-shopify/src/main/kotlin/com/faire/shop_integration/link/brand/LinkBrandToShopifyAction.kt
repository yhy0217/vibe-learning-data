package com.faire.shop_integration.link.brand

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.LinkBrandShopifyAppRequest
import com.faire.shop_integration.LinkBrandShopifyAppResponse
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class LinkBrandToShopifyAction @Inject private constructor(
    private val brandLinkManager: BrandLinkManager,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("$API_BRAND_PATH/link-shopify")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    fun linkShopifyApp(
        @RequestBody request: LinkBrandShopifyAppRequest,
    ): LinkBrandShopifyAppResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.brandToken ?: throw ApiException.unauthorized()
        val userToken = sessionData.userToken ?: throw ApiException.unauthorized()
        val shopifyStoreId = requireRequestNotNull(request.shopifyStoreId) { "Shopify store Id is required" }

        return linkShopifyApp(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(shopifyStoreId),
            userToken = userToken,
        )
    }

    fun linkShopifyApp(
        brandToken: Token<BRAND>,
        shopifyStoreId: ShopifyStoreId,
        userToken: Token<USER>,
    ): LinkBrandShopifyAppResponse {
        val posLinkToken = brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
            userToken = userToken,
        )

        return LinkBrandShopifyAppResponse(posLinkToken = posLinkToken.id)
    }
}
