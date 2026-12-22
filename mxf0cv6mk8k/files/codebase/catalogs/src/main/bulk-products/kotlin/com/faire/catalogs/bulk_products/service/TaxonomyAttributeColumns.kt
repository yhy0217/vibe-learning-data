package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier

internal object TaxonomyAttributeColumns {
    val IDENTIFIERS: Set<ProductColumnIdentifier> = setOf(
        ProductColumnIdentifier.CARE_INSTRUCTIONS,
        ProductColumnIdentifier.SEASON,
        ProductColumnIdentifier.PRIMARY_AESTHETIC,
        ProductColumnIdentifier.PRIMARY_OCCASION,
        ProductColumnIdentifier.PRIMARY_FIT,
        ProductColumnIdentifier.SECONDARY_AESTHETIC,
        ProductColumnIdentifier.SECONDARY_OCCASION,
        ProductColumnIdentifier.SECONDARY_FIT,
        ProductColumnIdentifier.COLOR,
        ProductColumnIdentifier.THEME,
        ProductColumnIdentifier.OCCASION,
        ProductColumnIdentifier.FIT,
        ProductColumnIdentifier.AESTHETIC,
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
        ProductColumnIdentifier.DIET_V2,
        ProductColumnIdentifier.PRODUCTION_V2,
        ProductColumnIdentifier.STORAGE_V2,
        ProductColumnIdentifier.SHELF_LIFE_V2,
        ProductColumnIdentifier.ALLERGENS_V2,
        ProductColumnIdentifier.ALCOHOL_BY_VOLUME_V2,
        ProductColumnIdentifier.INGREDIENTS_V2,
        ProductColumnIdentifier.PRODUCT_LANGUAGE,
        ProductColumnIdentifier.PRODUCT_MATERIALS,
        ProductColumnIdentifier.PRODUCT_PACKAGING,
        ProductColumnIdentifier.PRODUCT_PRODUCTION,
    )

    val IDENTIFIERS_BUILT_FROM_TAXONOMY_MAPPING: Set<ProductColumnIdentifier> =
        IDENTIFIERS - ProductColumnIdentifier.INGREDIENTS_V2
}
