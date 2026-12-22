package com.faire.carts

import com.faire.carts.persistence.DbBrand
import com.faire.carts.persistence.DbBrandPromoCollection
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.proto.CartBrandCacheable
import com.faire.core.cache.CoreWireCacheModule
import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.WireCacheExecutorFactory
import com.faire.core.cache.backfill.WireCacheBackfillModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItemWithoutProductFields
import com.google.inject.Provides
import com.squareup.wire.Message
import jakarta.inject.Singleton
import java.util.concurrent.Executor

internal object CartsWireCacheModule : KAbstractModule() {
    override fun configure() {
        install(CoreWireCacheModule)
        install(WireCacheBackfillModule)
        bind<WireAdapter>().to<RealWireAdapter>()

        newAnnotatedMapBinder<Class<out Message<*, *>>, WireCacheConfig, ForWireCache>().apply {
            addBinding(BrandPromoCollection::class.java).toInstance(DbBrandPromoCollection.WIRE_CACHE_CONFIG)
            addBinding(CartItemWithoutProductFields::class.java).toInstance(DbCartItem.WIRE_CACHE_CONFIG)
            addBinding(CartBrandCacheable::class.java).toInstance(DbBrand.WIRE_CACHE_CONFIG)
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
