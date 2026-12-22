package com.faire.vendor.dhl

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.UnfilteredWireMessageTypeAdapterFactory
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.inject.Provides
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForDhl

internal object DhlJsonModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForDhl
    internal fun providesGsonForDhl(wireTypeAdapterFactory: UnfilteredWireMessageTypeAdapterFactory): Gson {
        return GsonBuilder()
            .registerTypeAdapterFactory(wireTypeAdapterFactory)
            .create()
    }
}
