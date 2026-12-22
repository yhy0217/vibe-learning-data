package com.faire.misk.settings

import com.faire.webserver.settings.EndpointSettingAccessRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

internal class EndpointSettingAccessInterceptor private constructor(
    private val endpointSettingAccessRecorder: EndpointSettingAccessRecorder,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        try {
            chain.proceed(chain.httpCall)
        } finally {
            try {
                endpointSettingAccessRecorder.recordSettingAccessForCurrentEndpoint()
            } catch (_: Exception) {
                // ignore exceptions so we don't break the request
            }
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val endpointSettingAccessRecorder: EndpointSettingAccessRecorder,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return EndpointSettingAccessInterceptor(endpointSettingAccessRecorder)
        }
    }
}
