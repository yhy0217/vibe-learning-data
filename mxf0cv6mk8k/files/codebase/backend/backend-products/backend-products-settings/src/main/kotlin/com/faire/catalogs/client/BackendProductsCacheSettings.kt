package com.faire.catalogs.client

import com.faire.core.logging.proto.ProductArea
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.types.DurationValue

object BackendProductsCacheSettings : ObjectSettingsCollectionDefinition(ProductArea.PRODUCTS_API) {
    val BACKEND_PRODUCTS_CACHE_CATALOGS_CLIENT_GET_OWNING_BRANDS_TIMEOUT: ConfigurationSetting<DurationValue, Unit> by
        configuration(
            identifierType = SettingIdentifierType.NoIdentifier,
            docs = """
        Timeout for InternalGetOwningBrands RPC call. This must be fast to account for usage within transactions.
            """.trimIndent(),
            defaultValue = DurationValue.ofMillis(100),
        )
}
