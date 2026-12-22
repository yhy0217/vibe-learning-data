package com.faire.catalogs.bulk_products.attributes

import com.faire.catalogs.bulk_products.ProductColumnIdentifier

/**
 * Object that contains all product attribute column identifiers for the bulk uploader spreadsheet
 */
object ProductAttributeColumnIdentifiers {
    val IDENTIFIERS: Set<ProductColumnIdentifier> = setOf(
        ProductColumnIdentifier.PRIMARY_OCCASION,
        ProductColumnIdentifier.SECONDARY_OCCASION,
        ProductColumnIdentifier.OCCASION,
        ProductColumnIdentifier.PRIMARY_AESTHETIC,
        ProductColumnIdentifier.SECONDARY_AESTHETIC,
        ProductColumnIdentifier.AESTHETIC,
        ProductColumnIdentifier.PRIMARY_FIT,
        ProductColumnIdentifier.SECONDARY_FIT,
        ProductColumnIdentifier.FIT,
        ProductColumnIdentifier.CARE_INSTRUCTIONS,
        ProductColumnIdentifier.SEASON,
        ProductColumnIdentifier.DIET_V2,
        ProductColumnIdentifier.PRODUCTION_V2,
        ProductColumnIdentifier.STORAGE_V2,
        ProductColumnIdentifier.SHELF_LIFE_V2,
        ProductColumnIdentifier.ALLERGENS_V2,
        ProductColumnIdentifier.COLOR,
        ProductColumnIdentifier.THEME,
        ProductColumnIdentifier.MATERIAL,
        ProductColumnIdentifier.STONE_TYPE,
        ProductColumnIdentifier.STYLE,
        ProductColumnIdentifier.IS_SET,
        ProductColumnIdentifier.BEAUTY_CONCERNS,
        ProductColumnIdentifier.SIZE,
        ProductColumnIdentifier.INGREDIENT_PREFERENCES,
        ProductColumnIdentifier.FORMULATION_TYPE,
        ProductColumnIdentifier.FACE_MASK_TYPE,
        ProductColumnIdentifier.FRAGRANCE_NOTES,
        ProductColumnIdentifier.FRAGRANCE_FAMILY,
        ProductColumnIdentifier.MAKEUP_FINISH,
        ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2,
        ProductColumnIdentifier.PRODUCT_LANGUAGE,
        ProductColumnIdentifier.PRODUCT_PACKAGING,
        ProductColumnIdentifier.PRODUCT_PRODUCTION,
        ProductColumnIdentifier.PRODUCT_MATERIALS,
    )
}
