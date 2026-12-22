package com.faire.misk.web

import com.faire.core.tracing.setResource
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

internal class HttpActionResourceNameInterceptor(
    private val actionScopedResourceNameContainer: ActionScoped<HttpActionResourceNameContainer?>,
    private val tracer: Tracer,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        try {
            chain.proceed(chain.httpCall)
        } finally {
            val updatedResourceName = actionScopedResourceNameContainer.get()?.getResourceName()
            if (updatedResourceName != null) {
                tracer.activeSpan()?.setResource(updatedResourceName)
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val actionScopedResourceName: ActionScoped<HttpActionResourceNameContainer>,
        private val tracer: Tracer,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return HttpActionResourceNameInterceptor(
                actionScopedResourceName,
                tracer,
            )
        }
    }
}
