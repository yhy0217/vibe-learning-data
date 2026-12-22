// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object ProductTaxSettings : ObjectSettingsCollectionDefinition(ProductArea.TAXES) {

    val RECALCULATE_TAX_ON_BRAND_ORDERS_THROTTLE_WINDOW by configuration(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "Throttle window between when an option's tax profile updates and when the tax on orders is recalculated.",
        defaultValue = DurationValue.ofSeconds(2),
        // We use zero in tests to avoid creating delayed jobs.
        defaultTestValue = DurationValue.zero,
    )
}
