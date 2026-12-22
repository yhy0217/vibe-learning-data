package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.GetSyncTimesRequest
import com.faire.shop_integration.GetSyncTimesResponse
import com.faire.shop_integration.link.brand.BrandSyncTimesService
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerConfig
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerConfig
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

// We could replace this with annotations and guice bindings
private val posLinkShopifySyncConfigs = listOf(
    // Product
    ShopifyProductPullerConfig,
    ShopifyProductDeleterConfig,
    // Order
    ShopifyOrderPullerConfig,
    // Inventory/Location
    ShopifyLocationPullerConfig,
    ShopifyInventoryLevelPullerConfig,
)

// We could replace this with annotations and guice bindings
private val brandLinkShopifySyncConfigs = listOf(
    // Order
    ShopifyBrandOrderPusherConfig,
)

@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class GetShopifyBrandSyncTimesAction @Inject constructor(
    private val brandSyncTimesService: BrandSyncTimesService,
) : WebAction {

    @Post("$BRAND_ADMIN_URL_ROOT/shopify")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    @LogRequest
    fun getSyncTimes(
        @RequestBody request: GetSyncTimesRequest,
    ): GetSyncTimesResponse {
        val brandToken = request.token ?: throw BadRequestException("token is required")
        val syncTimes = brandSyncTimesService.getShopifySyncTimes(
            brandTokenString = brandToken,
            posLinkShopifySyncConfigs = posLinkShopifySyncConfigs,
            brandLinkShopifySyncConfigs = brandLinkShopifySyncConfigs,
        )

        return GetSyncTimesResponse(syncTimesByIdentifier = syncTimes.associateBy { it.uniqueIdentifierName!! })
    }
}
