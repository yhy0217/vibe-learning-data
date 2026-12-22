package com.faire.catalogs.products.search.query

import com.faire.catalogs.products.search.annotations.ForCatalogsBrandProductSearchShadowRead
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceShadowDataLoader.Companion.CATALOGS_APP_NAME
import com.faire.core.env.ServiceName
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.ShadowReadExecutor
import com.faire.multi_services.ShadowReadModule
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_SHADOW_READ_THREAD_POOL_SIZE
import com.faire.settings.Settings
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object CatalogsBrandProductSearchShadowReadModule : KAbstractModule() {
    override fun configure() {
        install(ShadowReadModule)
    }

    @Provides
    @ForCatalogsBrandProductSearchShadowRead
    @Singleton
    internal fun shadowReadExecutor(
        shadowReadExecutorFactory: ShadowReadExecutor.Factory,
        settings: Settings,
    ): ShadowReadExecutor {
        return shadowReadExecutorFactory.create(
            remoteServiceName = ServiceName(CATALOGS_APP_NAME),
            productArea = ProductArea.BRAND_PORTAL_SEARCH,
            threadPoolSize = settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_READ_THREAD_POOL_SIZE),
            maxThreadPoolQueueSize = 3,
        )
    }
}
