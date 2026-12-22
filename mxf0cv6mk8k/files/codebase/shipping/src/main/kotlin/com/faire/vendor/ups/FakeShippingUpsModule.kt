package com.faire.vendor.ups

import com.faire.common.sftp.FakeSftpClient
import com.faire.common.sftp.SftpClient
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import com.faire.vendor.ups.modules.ForUpsCustomSolution
import com.google.inject.Provides
import jakarta.inject.Singleton

object FakeShippingUpsModule : KAbstractModule() {
    override fun configure() {
        bind<SftpClient>().annotatedWith<ForUpsCustomSolution>().toInstance(FakeSftpClient())
    }

    @Provides
    @Singleton
    internal fun providesFakeUpsServiceApis(): Map<UpsServiceAccount, UpsServiceApi> {
        return UpsServiceAccount.entries.associateWith { FakeUpsServiceApi() }
    }
}
