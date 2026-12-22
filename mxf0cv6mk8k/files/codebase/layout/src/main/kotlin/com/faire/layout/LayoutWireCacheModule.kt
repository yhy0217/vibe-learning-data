package com.faire.layout

import com.faire.core.cache.CoreWireCacheModule
import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.WireCacheEntityModule
import com.faire.core.cache.WireCacheExecutorFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.layout.persistence.DbFlashSale
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbRetailer
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FlashSale
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.google.inject.Provides
import com.squareup.wire.Message
import jakarta.inject.Singleton
import java.util.concurrent.Executor

internal object LayoutWireCacheModule : KAbstractModule() {
    override fun configure() {
        install(CoreWireCacheModule)
        bind<WireAdapter>().to<RealWireAdapter>()

        install(WireCacheEntityModule.create<LayoutProduct, DbProduct>())
        install(WireCacheEntityModule.create<LayoutBrand, DbBrand>())
        install(WireCacheEntityModule.create<LayoutRetailer, DbRetailer>())
        install(WireCacheEntityModule.create<BrandPromoCollection, DbBrandPromoCollection>())
        install(WireCacheEntityModule.create<FlashSale, DbFlashSale>())

        newAnnotatedMapBinder<Class<out Message<*, *>>, WireCacheConfig, ForWireCache>().apply {
            addBinding(Product::class.java).toInstance(DbProduct.WIRE_CACHE_CONFIG)
            addBinding(Brand::class.java).toInstance(DbBrand.WIRE_CACHE_CONFIG)
            addBinding(LayoutRetailer::class.java).toInstance(DbRetailer.WIRE_CACHE_CONFIG)
            addBinding(BrandPromoCollection::class.java).toInstance(DbBrandPromoCollection.WIRE_CACHE_CONFIG)
            addBinding(FlashSale::class.java).toInstance(DbFlashSale.WIRE_CACHE_CONFIG)
        }
    }

    @Provides
    @Singleton
    @ForWireCache
    fun provideRedisExecutorService(
        wireCacheExecutorFactory: WireCacheExecutorFactory,
    ): Executor = wireCacheExecutorFactory.newRedisStoreExecutor()

    @Provides
    @Singleton
    @ForWireCacheDynamo
    fun provideDynamoExecutorService(
        wireCacheExecutorFactory: WireCacheExecutorFactory,
    ): Executor = wireCacheExecutorFactory.newDynamoStoreExecutor()
}
