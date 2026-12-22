package com.faire.catalogs.client

import com.faire.catalogs.proto.lead_time.CatalogsMigratingLeadTimeApiRPCServiceClient
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

object FakeCatalogsLeadTimeServiceClientModule : KAbstractModule() {
    override fun configure() {
        bind<CatalogsMigratingLeadTimeApiRPCServiceClient>().to<FakeCatalogsLeadTimeApiRPCServiceClient>()
    }

    @Provides
    @Singleton
    @Named("CatalogLeadTimeRpcRecorder")
    internal fun providesFakeRpcClientRequestRecorder(): FakeRpcClientRequestRecorder {
        return FakeRpcClientRequestRecorder()
    }
}
