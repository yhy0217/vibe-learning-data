package com.faire.vendor.ups.modules

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.UnfilteredWireMessageTypeAdapterFactory
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ForUps

object UpsJsonModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForUps
    internal fun providesGsonForUps(wireTypeAdapterFactory: UnfilteredWireMessageTypeAdapterFactory): Gson {
        return GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE)
            .registerTypeAdapterFactory(wireTypeAdapterFactory)
            .create()
    }
}
