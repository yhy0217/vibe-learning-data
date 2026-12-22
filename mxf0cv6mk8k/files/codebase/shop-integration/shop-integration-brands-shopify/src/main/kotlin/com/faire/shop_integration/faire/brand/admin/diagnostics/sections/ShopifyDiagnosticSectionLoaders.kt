package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyDiagnosticSectionLoaders @Inject constructor(
    brandLinkLoader: BrandLinkSectionLoader,
    shopifyProductLoader: ShopifyProductSectionLoader,
    productMatchLoader: ProductMatchSectionLoader,
    liveCatalogLoader: LiveCatalogSectionLoader,
    variantImportVerdictLoader: VariantImportVerdictSectionLoader,
    storedValidationLoader: StoredValidationSectionLoader,
    productConversionLoader: ProductConversionSectionLoader,
    catalogImportLoader: CatalogImportSectionLoader,
    faireProductLinksLoader: FaireProductLinksSectionLoader,
    faireOptionLinksLoader: FaireOptionLinksSectionLoader,
    syncSettingsLoader: SyncSettingsSectionLoader,
    inventoryStateLoader: InventoryStateSectionLoader,
    shopifySyncFieldsLoader: ShopifySyncFieldsSectionLoader,
    priceExpectationLoader: PriceExpectationSectionLoader,
) {
    val all: List<DiagnosticSectionLoader<*>> = listOf(
        brandLinkLoader,
        shopifyProductLoader,
        productMatchLoader,
        liveCatalogLoader,
        variantImportVerdictLoader,
        storedValidationLoader,
        productConversionLoader,
        catalogImportLoader,
        faireProductLinksLoader,
        faireOptionLinksLoader,
        syncSettingsLoader,
        inventoryStateLoader,
        shopifySyncFieldsLoader,
        priceExpectationLoader,
    )
}
