package com.faire.catalogs.bulk_products

import com.faire.brand.FakeInternalBrandProductCountsClientModule
import com.faire.brand.FakeInternalBrandStateClientModule
import com.faire.brand.FakeInternalBulkImportExportEmailClientModule
import com.faire.brand.FakeInternalProductArrangementClientModule
import com.faire.brand.InternalBrandTaxRatesServiceApi
import com.faire.brand.catalog.client.FakeInternalBrandCatalogUpdateRequisitionClientModule
import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.documents.FakeInternalDocumentClientModule
import com.faire.users.FakeInternalUserIdentityClientModule
import com.faire.webserver.websocket.ConnectedClientsRouter
import com.faire.webserver.websocket.TestConnectedClientsRouter

object TestCatalogsBulkProductsClientsModule : KAbstractModule() {
    override fun configure() {
        install(FakeInternalBrandProductCountsClientModule)
        install(FakeInternalBrandStateClientModule)
        install(FakeInternalBulkImportExportEmailClientModule)
        install(FakeInternalProductArrangementClientModule)
        install(FakeInternalBrandCatalogUpdateRequisitionClientModule)
        install(FakeInternalUserIdentityClientModule)
        install(FakeInternalDocumentClientModule)

        bind<InternalBrandTaxRatesServiceApi>().to<FakeInternalBrandTaxRatesServiceApi>()
        bind<ConnectedClientsRouter>().to<TestConnectedClientsRouter>()
        bindSet<ResettableFake> {
            to<FakeInternalBrandTaxRatesServiceApi>()
            to<TestConnectedClientsRouter>()
        }
    }
}
