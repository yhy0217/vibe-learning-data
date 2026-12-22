@file:Suppress("PreventBannedImports")

package com.faire.misk.load_shedding

import com.faire.api.ApiException.Companion.loadShedding
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.webserver.load_shedding.LoadSheddingLatencyLimiter
import misk.Action
import misk.web.AvailableWhenDegraded
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.reflect.full.findAnnotation

internal class LoadSheddingLatencyInterceptor private constructor(
    private val limiter: LoadSheddingLatencyLimiter,
    private val requestInformation: ActionScopedOptional<RequestInformation>,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        limiter.limit(
            request = requestInformation.getOrThrow(),
            refuseBlock = {
                throw loadShedding(message = "Service is overloaded.")
            },
            proceedBlock = {
                chain.proceed(chain.httpCall)
                chain.httpCall.statusCode
            },
        )
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val limiter: LoadSheddingLatencyLimiter,
        private val requestInformation: ActionScopedOptional<RequestInformation>,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor? {
            if (action.function.findAnnotation<AvailableWhenDegraded>() != null) return null

            return LoadSheddingLatencyInterceptor(
                limiter = limiter,
                requestInformation = requestInformation,
            )
        }
    }
}
