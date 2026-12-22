package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopifyOAuthSetting.ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216
import com.faire.shop_integration.pos.shopify.ShopifySalesChannelOAuthPermissionsProvider
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.util.ShopifyAccessScopeUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Decides which capabilities a Faire Sales Channel pos link gets when a shop installs or reauthorizes the app. */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelLinkCapabilitiesResolver @Inject constructor(
    private val settings: Settings,
    private val shopifySalesChannelOAuthPermissionsProvider: ShopifySalesChannelOAuthPermissionsProvider,
) {
    fun resolve(shopifyStoreId: ShopifyStoreId, grantedScopes: Set<String>): Set<LinkCapability> {
        if (!settings.get(shopifyStoreId.merchantId, ENABLE_SHOPIFY_SALES_CHANNEL_GRANTED_SCOPE_CAPABILITIES_261216)) {
            return getRequestedCapabilities()
        }

        return toCapabilities(grantedScopes)
    }

    fun getRequestedCapabilities(): Set<LinkCapability> {
        return toCapabilities(shopifySalesChannelOAuthPermissionsProvider.getPermissions()) +
            DbBrandLink.SHOPIFY_SALES_CHANNEL_DEFAULT_ABILITIES
    }

    private fun toCapabilities(scopes: Collection<String>): Set<LinkCapability> {
        return ShopifyAccessScopeUtils.toLinkCapabilities(scopes)
    }
}
