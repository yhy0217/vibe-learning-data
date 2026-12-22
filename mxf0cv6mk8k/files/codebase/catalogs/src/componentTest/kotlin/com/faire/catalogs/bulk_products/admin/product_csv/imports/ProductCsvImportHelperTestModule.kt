package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.InternalBulkImportExportEmailClient
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.documents.FakeInternalDocumentClientModule
import com.faire.documents.InternalDocumentClient

internal object ProductCsvImportHelperTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
        install(FakeInternalBulkImportExportEmailClientModule)
        install(FakeInternalDocumentClientModule)

        bind<InternalBulkImportExportEmailClient>()
        bind<InternalDocumentClient>()
    }
}
