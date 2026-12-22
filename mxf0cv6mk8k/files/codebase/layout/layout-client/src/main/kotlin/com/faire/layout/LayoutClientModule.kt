package com.faire.layout

import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.services.GrpcLayoutServiceRPCClient
import com.faire.layout.services.LayoutServiceRPCClient
import com.google.inject.Provides
import jakarta.inject.Singleton

object LayoutClientModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun providesLayoutServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
    ): LayoutServiceRPCClient {
        return GrpcLayoutServiceRPCClient(
            s2sGrpcClientFactory.create(
                serviceUrl = "http://layout-web",
            ),
        )
    }
}
