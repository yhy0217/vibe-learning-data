package com.faire.misk.sessions

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.misk.inject.KAbstractModule
import com.faire.session.GrpcSessionsClient
import com.faire.session.SessionsClient
import com.google.inject.Provides
import jakarta.inject.Singleton

class RealSessionsApiModule : KAbstractModule() {
    @Singleton
    @Provides
    internal fun provideRealSessionsApiModule(
        configVars: ConfigVars,
        s2sGrpcClientFactory: S2sGrpcClientFactory,
    ): SessionsClient {
        val sessionsBaseUrl = configVars.getString(CoreConfigKey.SESSIONS_BASE_URL)
        return GrpcSessionsClient(s2sGrpcClientFactory.create(sessionsBaseUrl))
    }
}
