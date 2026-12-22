// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object BackendProductsPersistenceSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCTS) {
    val MONOLITH_PRODUCT_MODEL_OUT_OF_BAND_PARENT_THROTTLE_WINDOW by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Throttle window between a parent request and when it will be processed.",
        defaultValue = DurationValue.ofSeconds(1),
        // We use zero in tests to avoid creating delayed jobs.
        defaultTestValue = DurationValue.zero,
    )
}
