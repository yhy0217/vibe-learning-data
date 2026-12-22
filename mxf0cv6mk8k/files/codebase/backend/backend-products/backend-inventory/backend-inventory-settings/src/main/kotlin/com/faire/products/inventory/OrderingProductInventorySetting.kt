// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.FeatureToggleSetting
import com.faire.settings.definitions.ServiceSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object OrderingProductInventorySetting : ObjectSettingsCollectionDefinition(ProductArea.INVENTORY) {
    val REDIS_INVENTORY_CACHE_TTL: ServiceSetting<DurationValue> by serviceConfiguration(
        docs = "How long to keep inventory values in redis cache",
        defaultValue = DurationValue.ofHours(30),
    )

    val COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Number of products to page through per transaction when re-syncing a brand's committed inventory",
        defaultValue = 500,
    )

    val USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022: FeatureToggleSetting<Boolean, Token<BRAND>> by featureToggle(
        identifierType = SettingIdentifierType.BrandToken,
        docs = "When enabled, canceling an order item whose committed inventory was already released by its backorder " +
            "does not release it again, based on the order item canceled event's committedInventoryPreviouslyReleased.",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "2027-04-22",
    )
}
