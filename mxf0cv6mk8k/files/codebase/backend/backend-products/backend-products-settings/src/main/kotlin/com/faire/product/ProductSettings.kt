// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition

object ProductSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCTS_API) {

    val BULK_UPDATE_PRODUCT_LIFECYCLE_STATE_EXECUTOR_THREAD_POOL_SIZE: ConfigurationSetting<Int, Unit> by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        defaultValue = 16,
        defaultTestValue = 1,
        docs = """
        Thread pool size for bulk update product lifecycle states API.
        Restarting the `backend-web` pods is required for this setting to take effect if the setting value is changed.
        """.trimIndent(),
    )
}
