package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

/**
 * Canonical content sync fields for Shopify → Faire content sync.
 *
 * Each field's [faireMaskPath] is the authoritative Faire product update mask path used by the
 * write path, listener filters, and field→attribute mapping.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal enum class ContentSyncField(
    val faireMaskPath: String,
) {
    NAME("name"),
    DESCRIPTION("description"),
    IMAGES("images"),
    SKU("brandCode"),
    UPC("gtin"),
    HARMONIZED_SYSTEM_CODE("tariffCode"),
    WEIGHT("measurements"),
    COUNTRY_OF_ORIGIN("madeInCountry"),
    ;

    fun hasChangedIn(changeSet: ChangeSet): Boolean {
        return when (this) {
            NAME -> changeSet.containsProperty(DbPosProduct::name)
            DESCRIPTION -> changeSet.containsProperty(DbPosProduct::description)
            IMAGES -> changeSet.containsProperty(DbPosProduct::imagesV2) ||
                changeSet.anyUpdatedItemHasPropertyChange(
                    collectionProperty = DbPosProduct::options,
                    property = DbPosProductOption::imagesV2,
                )
            SKU -> changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::sku,
            )
            UPC -> changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::upc,
            )
            HARMONIZED_SYSTEM_CODE -> changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::harmonized_system_code,
            )
            WEIGHT -> changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::mass,
            ) || changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::mass_unit,
            )
            COUNTRY_OF_ORIGIN -> changeSet.anyUpdatedItemHasPropertyChange(
                collectionProperty = DbPosProduct::options,
                property = DbPosProductOption::countryOfOrigin,
            )
        }
    }

    companion object {
        val OPTION_LEVEL_OPTION_MASK_FIELDS = setOf(
            SKU,
            UPC,
            HARMONIZED_SYSTEM_CODE,
            WEIGHT,
        )
        val OPTION_LEVEL_TEXT_FIELDS = OPTION_LEVEL_OPTION_MASK_FIELDS + COUNTRY_OF_ORIGIN
        val TEXT_FIELDS = setOf(NAME, DESCRIPTION) + OPTION_LEVEL_TEXT_FIELDS
    }
}

/**
 * A `null` scope means "all fields", per the [ContentSyncField]-scoped job convention.
 */
internal fun Set<ContentSyncField>?.includes(field: ContentSyncField): Boolean = this == null || field in this
