package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.core.cache.CoreWireCacheModule
import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheEntityModule
import com.faire.core.cache.WireCacheExecutorFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.Executor

object ProductsWireCacheModule : KAbstractModule() {
    override fun configure() {
        install(CoreWireCacheModule)
        bind<WireAdapter>().to<RealWireAdapter>()

        install(WireCacheEntityModule.create<Product, DbCatalogProduct>())
        install(WireCacheEntityModule.create<ProductOption, DbCatalogProductOption>())
    }

    @Provides
    @Singleton
    @ForWireCache
    internal fun provideRedisExecutorService(
        wireCacheExecutorFactory: WireCacheExecutorFactory,
    ): Executor = wireCacheExecutorFactory.newRedisStoreExecutor()

    @Provides
    @Singleton
    @ForWireCacheDynamo
    internal fun provideDynamoExecutorService(
        wireCacheExecutorFactory: WireCacheExecutorFactory,
    ): Executor = wireCacheExecutorFactory.newDynamoStoreExecutor()
}
