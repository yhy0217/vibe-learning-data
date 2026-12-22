package com.faire.layout

import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.GrpcInternalLayoutServiceClient
import com.faire.proto.data.InternalLayoutServiceClient
import com.google.inject.Provides
import jakarta.inject.Singleton

object InternalLayoutClientModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun providesInternalLayoutServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
    ): InternalLayoutServiceClient {
        return GrpcInternalLayoutServiceClient(
            s2sGrpcClientFactory.create(
                serviceUrl = "http://layout-web",
            ),
        )
    }
}
