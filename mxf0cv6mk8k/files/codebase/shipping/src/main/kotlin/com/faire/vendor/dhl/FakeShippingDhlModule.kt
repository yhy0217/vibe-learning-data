package com.faire.vendor.dhl

import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.dhl.api.DhlServiceAccount
import com.faire.vendor.dhl.api.DhlServiceApi
import com.faire.vendor.dhl.api.FakeDhlServiceApi
import com.google.inject.Provides
import jakarta.inject.Singleton

object FakeShippingDhlModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun providesFakeDhlServiceApis(): Map<DhlServiceAccount, DhlServiceApi> {
        return DhlServiceAccount.entries.associateWith { FakeDhlServiceApi() }
    }
}
