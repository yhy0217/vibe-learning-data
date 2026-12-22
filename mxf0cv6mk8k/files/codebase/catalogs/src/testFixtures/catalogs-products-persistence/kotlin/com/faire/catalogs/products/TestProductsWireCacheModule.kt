package com.faire.catalogs.products

import com.faire.core.cache.ForWireCache
import com.faire.core.cache.ForWireCacheDynamo
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Singleton
import java.util.concurrent.Executor

object TestProductsWireCacheModule : Module by Modules.override(ProductsWireCacheModule).with(
    object : KAbstractModule() {
        @Provides
        @Singleton
        @ForWireCache
        fun provideRedisExecutor(
            faireExecutors: FaireExecutors,
        ): Executor = faireExecutors.newDirectExecutorService("test-wirecache-redis-store")

        @Provides
        @Singleton
        @ForWireCacheDynamo
        fun provideDynamoExecutor(
            faireExecutors: FaireExecutors,
        ): Executor = faireExecutors.newDirectExecutorService("test-wirecache-dynamo-store")
    },
)
