package com.faire.layout.thematic_ideas

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.flare.proto.client.FlareS2SServiceClient
import com.faire.flare.proto.client.GrpcFlareS2SServiceClient
import com.google.inject.Provides
import jakarta.inject.Singleton

internal object ThematicIdeasFlareModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun providesFlareS2SServiceClient(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        configVars: ConfigVars,
    ): FlareS2SServiceClient = GrpcFlareS2SServiceClient(
        s2sGrpcClientFactory.create(configVars.getString(BackendConfigKey.AI_TOOLS_BASE_URL)),
    )
}
