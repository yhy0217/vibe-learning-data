package com.faire.misk.load_shedding

import com.faire.core.env.ConfigVars
import com.faire.core.time.LatencyAdder
import com.faire.webserver.load_shedding.LoadSheddingLatencyLimiter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

internal class LatencyPaddingInterceptor private constructor(
    private val configVars: ConfigVars,
    private val latencyAdder: LatencyAdder,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        chain.proceed(chain.httpCall)

        if (LoadSheddingLatencyLimiter.isPodUnderLoadSheddingTesting(configVars)) {
            latencyAdder.addLatency()
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val configVars: ConfigVars,
        private val latencyAdder: LatencyAdder,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = LatencyPaddingInterceptor(
            latencyAdder = latencyAdder,
            configVars = configVars,
        )
    }
}
