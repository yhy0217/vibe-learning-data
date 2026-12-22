package com.faire.catalogs.products.search

import com.faire.catalogs.products.search.annotations.ForCatalogsBrandProductSearchShadowRead
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.FakeShadowReadExecutor
import com.faire.multi_services.ShadowReadExecutor
import com.google.inject.Provides
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
object CatalogsBrandProductsSearchServiceShadowTestModule : KAbstractModule() {
    private val fakeShadowReadExecutor = FakeShadowReadExecutor()

    override fun configure() {
        bind<FakeShadowReadExecutor>().toInstance(fakeShadowReadExecutor)
    }

    @Provides
    @ForCatalogsBrandProductSearchShadowRead
    @Singleton
    internal fun shadowReadExecutor(): ShadowReadExecutor = fakeShadowReadExecutor
}
