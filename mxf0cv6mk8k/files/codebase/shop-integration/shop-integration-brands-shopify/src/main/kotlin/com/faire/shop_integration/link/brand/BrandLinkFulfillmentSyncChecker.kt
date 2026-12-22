package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_PREFERENCE_UNKNOWN
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.ShopifyBrandFulfillmentSyncChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Singleton
internal class BrandLinkFulfillmentSyncChecker @Inject constructor(
    private val settings: Settings,
) : ShopifyBrandFulfillmentSyncChecker {
    override fun isIntegrationToFaireSyncEnabled(session: ReadSession, posLinkId: Id<DbPosLink>): Boolean {
        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId) ?: return false

        if (!settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106)) {
            return false
        }

        return when (dbBrandLink.fulfillmentSyncPreference) {
            FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE,
            FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
            -> true
            FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION,
            FULFILLMENT_SYNC_OFF,
            FULFILLMENT_SYNC_PREFERENCE_UNKNOWN,
            -> false
        }
    }
}
