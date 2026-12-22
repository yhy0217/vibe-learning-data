package com.faire.misk.logging

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.tracing.setResource
import com.faire.misk.web.marshall.MarshallerResponseHolder
import com.faire.webserver.url_mapping.UrlBinding
import io.opentracing.Tracer
import io.opentracing.tag.Tags
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

/**
 * Sets basic request-level context on the trace span.
 */
internal class TracingContextInterceptor private constructor(
    private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
    private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
    private val tracer: Tracer,
    private val successForcing: Boolean,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val urlBinding = actionScopedUrlBinding.getIfInScope()
        val activeSpan = tracer.activeSpan()

        // Fix up span resource tags as a templated path
        if (urlBinding != null) {
            val httpMethod = urlBinding.httpMethod.uppercase()
            val boundPath = urlBinding.templatedPath
            activeSpan?.setResource("$httpMethod $boundPath")
        }

        // There is no try-catch here as any exception would have been caught by misk:
        // https://github.com/cashapp/misk/blob/6c11defab0c3c77533aa9412d448dd896d7911a7/misk/src/main/kotlin/misk/web/exceptions/ExceptionHandlingInterceptor.kt#L53
        chain.proceed(chain.httpCall)

        if (activeSpan != null) {
            // When the status code is 404, and we don't have a urlBinding, or it's bound to the NotFound method,
            // it means that the requested path doesn't exist. In this case, we want tag the span's resource as 404.
            if (chain.httpCall.networkStatusCode == 404 && (urlBinding == null || urlBinding.isPathNotFound())) {
                activeSpan.setResource("404")
            }

            // Force the trace to be a success regardless of status codes as long as we didn't throw an exception ourselves.
            // This works by overriding misk's native behavior as this interceptor runs at `BeforeContentEncoding`:
            // https://github.com/cashapp/misk/blob/3eada58bd5aceb39c78737563a9afdb731141eca/misk/src/main/kotlin/misk/web/interceptors/TracingInterceptor.kt#L77
            if (successForcing && actionScopedMarshallerResponseHolder.get().exceptionalStatusCodes == null) {
                Tags.ERROR.set(activeSpan, false)
            }
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
        private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
        private val tracer: Tracer,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return TracingContextInterceptor(
                actionScopedMarshallerResponseHolder = actionScopedMarshallerResponseHolder,
                actionScopedUrlBinding = actionScopedUrlBinding,
                tracer = tracer,
                successForcing = false,
            )
        }
    }

    @Singleton
    internal class SuccessForcingFactory @Inject constructor(
        private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
        private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
        private val tracer: Tracer,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return TracingContextInterceptor(
                actionScopedMarshallerResponseHolder = actionScopedMarshallerResponseHolder,
                actionScopedUrlBinding = actionScopedUrlBinding,
                tracer = tracer,
                successForcing = true,
            )
        }
    }
}

private fun UrlBinding.isPathNotFound(): Boolean =
    this.templatedPath == "/{path:.*}" &&
        this.method.name == "notFound" &&
        this.method.declaringClass.name == "misk.web.actions.NotFoundAction"
