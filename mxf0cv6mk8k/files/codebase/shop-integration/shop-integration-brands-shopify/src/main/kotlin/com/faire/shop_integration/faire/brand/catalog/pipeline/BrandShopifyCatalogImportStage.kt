package com.faire.shop_integration.faire.brand.catalog.pipeline

internal enum class BrandShopifyCatalogImportStage {
    PULL_PRODUCTS,
    LINK_BY_SKU,
    CHOOSE_ENTITY_RESOLUTION_OR_CREATION,
    ENTITY_RESOLUTION,
    CREATE_FAIRE_PRODUCTS,
}
