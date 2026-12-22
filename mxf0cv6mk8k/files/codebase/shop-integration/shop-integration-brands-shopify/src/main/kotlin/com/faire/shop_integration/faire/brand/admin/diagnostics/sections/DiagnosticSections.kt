package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection

internal object DiagnosticSections {
    val BRAND_LINKS = DiagnosticSection.of<BrandLinkSnapshot>("brand_links")
    val SHOPIFY_PRODUCT = DiagnosticSection.of<ShopifyProductSnapshot>("shopify_product")
    val PRODUCT_MATCHES = DiagnosticSection.of<ProductMatchSnapshot>("product_matches")
    val LIVE_CATALOG = DiagnosticSection.of<LiveCatalogSnapshot>("live_catalog")
    val VARIANT_IMPORT_VERDICTS = DiagnosticSection.of<VariantImportVerdicts>("variant_import_verdicts")
    val STORED_VALIDATION = DiagnosticSection.of<StoredValidationSnapshot>("stored_validation")
    val PRODUCT_CONVERSION = DiagnosticSection.of<ProductConversionSnapshot>("product_conversion")
    val CATALOG_IMPORTS = DiagnosticSection.of<CatalogImportSnapshot>("catalog_imports")
    val FAIRE_PRODUCT_LINKS = DiagnosticSection.of<FaireProductLinksSnapshot>("faire_product_links")
    val FAIRE_OPTION_LINKS = DiagnosticSection.of<FaireOptionLinksSnapshot>("faire_option_links")
    val SYNC_SETTINGS = DiagnosticSection.of<SyncSettingsSnapshot>("sync_settings")
    val INVENTORY_STATE = DiagnosticSection.of<InventoryStateSnapshot>("inventory_state")
    val SHOPIFY_SYNC_FIELDS = DiagnosticSection.of<ShopifySyncFieldsSnapshot>("shopify_sync_fields")
    val PRICE_EXPECTATION = DiagnosticSection.of<PriceExpectationSnapshot>("price_expectation")
}
