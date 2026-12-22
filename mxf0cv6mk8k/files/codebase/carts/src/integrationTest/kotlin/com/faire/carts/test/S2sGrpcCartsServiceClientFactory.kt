package com.faire.carts.test

import com.faire.carts.proto.GrpcCartsServiceClient
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.http.InternalServicesUtils
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import misk.web.jetty.JettyService
import okhttp3.Interceptor
import okhttp3.Response

internal object S2sGrpcCartsServiceClientFactory {
    fun create(
        s2sGrpcClientFactory: S2sGrpcClientFactory,
        jettyService: JettyService,
        configVars: ConfigVars,
        callingServiceName: String,
        sessionCookie: String? = null,
    ): GrpcCartsServiceClient {
        configVars.overrideConfigValue(CoreConfigKey.POD_NAME, "")
        val grpcClient = s2sGrpcClientFactory.create(
            serviceUrl = jettyService.httpServerUrl,
            interceptor = AddInternalServiceHeaderInterceptor(
                callingServiceName = callingServiceName,
                sessionCookie = sessionCookie,
            ),
        )
        configVars.resetOverrides()
        return GrpcCartsServiceClient(grpcClient)
    }
}

internal class AddInternalServiceHeaderInterceptor(
    private val callingServiceName: String,
    private val sessionCookie: String? = null,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val outgoingRequest = chain.request()
        val builder = outgoingRequest.newBuilder()

        builder.removeHeader(InternalServicesUtils.SERVICE_HEADER)
        builder.addHeader(InternalServicesUtils.SERVICE_HEADER, callingServiceName)
        if (sessionCookie != null) {
            builder.removeHeader(WEB_REQUEST_SESSION_HEADER)
            builder.addHeader(WEB_REQUEST_SESSION_HEADER, sessionCookie)
        }
        return chain.proceed(builder.build())
    }
}
