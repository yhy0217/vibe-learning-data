package com.faire.vendor.fedex

import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.fedex.api.FakeFedExServiceApi
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object FakeShippingFedExModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun providesFakeFedExServiceApis(): Map<FedExServiceAccount, FedExServiceApi> {
        return FedExServiceAccount.entries.associateWith { FakeFedExServiceApi() }
    }
}
