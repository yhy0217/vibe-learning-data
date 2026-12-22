package com.faire.shop_integration.link.brand

import com.faire.shop_integration.RetailerPosBrandLinkSettings
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import java.time.Instant

/**
 * Wiring for a single per-field content sync column: how to read the requested value off the incoming
 * field settings, read the current value off the entity, and enable/disable it on the entity.
 */
internal data class ContentSyncFieldConfig(
    val contentSyncField: ContentSyncField,
    val requested: RetailerPosBrandLinkSettings.ContentSyncFieldSettings.() -> Boolean?,
    val current: DbBrandLink.() -> Boolean,
    val enable: DbBrandLink.(Instant) -> Unit,
    val disable: DbBrandLink.() -> Unit,
) {
    companion object {
        /**
         * Single source of truth for the per-field content sync columns. Adding a new content sync field
         * only requires a new entry here; the apply/enable-all/disable-all paths iterate this list.
         */
        val ALL = listOf(
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.NAME,
                requested = { pushNames },
                current = { pushNames },
                enable = { now -> enablePushNames(now) },
                disable = { disablePushNames() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.DESCRIPTION,
                requested = { pushDescriptions },
                current = { pushDescriptions },
                enable = { now -> enablePushDescriptions(now) },
                disable = { disablePushDescriptions() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.IMAGES,
                requested = { pushImages },
                current = { pushImages },
                enable = { now -> enablePushImages(now) },
                disable = { disablePushImages() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.SKU,
                requested = { pushSku },
                current = { pushSku },
                enable = { now -> enablePushSku(now) },
                disable = { disablePushSku() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.UPC,
                requested = { pushUpc },
                current = { pushUpc },
                enable = { now -> enablePushUpc(now) },
                disable = { disablePushUpc() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.HARMONIZED_SYSTEM_CODE,
                requested = { pushHarmonizedSystemCode },
                current = { pushHarmonizedSystemCode },
                enable = { now -> enablePushHarmonizedSystemCode(now) },
                disable = { disablePushHarmonizedSystemCode() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.WEIGHT,
                requested = { pushWeight },
                current = { pushWeight },
                enable = { now -> enablePushWeight(now) },
                disable = { disablePushWeight() },
            ),
            ContentSyncFieldConfig(
                contentSyncField = ContentSyncField.COUNTRY_OF_ORIGIN,
                requested = { pushCountryOfOrigin },
                current = { pushCountryOfOrigin },
                enable = { now -> enablePushCountryOfOrigin(now) },
                disable = { disablePushCountryOfOrigin() },
            ),
        )
    }
}
