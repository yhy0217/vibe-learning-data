// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.purchasability

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.BRAND_WEB
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PUBLIC
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ApparelCollectionExtensionSettings : ObjectSettingsCollectionDefinition(ProductArea.CORE_COLLECTIONS) {

    val PBC_COLLECTION_MAX_PRODUCTS_230201: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "determine max number of product in a collection",
        defaultValue = 50,
        exposeToPages = exposeToPages(PUBLIC, BRAND_WEB),
    )
}
