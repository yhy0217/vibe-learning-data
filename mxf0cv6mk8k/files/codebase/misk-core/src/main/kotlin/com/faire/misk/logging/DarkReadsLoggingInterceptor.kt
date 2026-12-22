package com.faire.misk.logging

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.webserver.filters.DarkReadRequestAnnotationProcessor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

internal class DarkReadsLoggingInterceptor private constructor(
    private val requestInformation: ActionScopedOptional<RequestInformation>,
    private val darkReadRequestAnnotationProcessor: DarkReadRequestAnnotationProcessor,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        darkReadRequestAnnotationProcessor.annotate { requestInformation.getIfInScope()?.getHeader(it) }
        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val requestInformation: ActionScopedOptional<RequestInformation>,
        private val darkReadRequestAnnotationProcessor: DarkReadRequestAnnotationProcessor,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return DarkReadsLoggingInterceptor(requestInformation, darkReadRequestAnnotationProcessor)
        }
    }
}
