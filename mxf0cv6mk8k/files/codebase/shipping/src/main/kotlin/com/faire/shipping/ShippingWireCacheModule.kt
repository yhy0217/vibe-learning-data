package com.faire.shipping

import com.faire.core.cache.CoreWireCacheModule
import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.WireCacheExecutorFactory
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import com.squareup.wire.Message
import jakarta.inject.Singleton
import java.util.concurrent.Executor

object ShippingWireCacheModule : KAbstractModule() {
    override fun configure() {
        install(CoreWireCacheModule)
        bind<WireAdapter>().to<RealWireAdapter>()
        newAnnotatedMapBinder<Class<out Message<*, *>>, WireCacheConfig, ForWireCache>().apply {}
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
