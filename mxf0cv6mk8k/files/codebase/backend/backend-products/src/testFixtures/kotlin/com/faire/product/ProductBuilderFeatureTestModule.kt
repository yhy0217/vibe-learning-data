package com.faire.product

import com.faire.brand.BrandCatalogLocaleKeyProviderDataLoaderModule
import com.faire.brand.CoreBrandCatalogModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.FakeImagesModule
import com.faire.internal_service.InternalImageServiceModule
import com.faire.product.wire.response_filters.ProductWireFiltersModule
import com.faire.taxes.ProductTaxCodeReaderModule
import com.faire.taxonomy.default_type.DefaultTaxonomyTypeTestUtilModule

object ProductBuilderFeatureTestModule : KAbstractModule() {
    override fun configure() {
        install(ProductBuilderTestModule)
        install(BackendFakeCatalogsServiceClientModule)
        install(BackendProductsEntitiesModule)
        install(BackendProductCatalogsReplicationModule)
        install(ProductWireFiltersModule)
        install(BackendProductsCacheModule)
        install(CoreBrandCatalogModule)
        install(BrandCatalogLocaleKeyProviderDataLoaderModule)
        install(FakeImagesModule)
        install(InternalImageServiceModule)
        install(ProductTaxCodeReaderModule)
        install(DefaultTaxonomyTypeTestUtilModule)
    }
}
