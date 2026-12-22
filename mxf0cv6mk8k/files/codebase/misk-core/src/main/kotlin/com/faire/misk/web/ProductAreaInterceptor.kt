package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.patchLoggingContext
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.setProductArea
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain

/**
 * Similar to [com.faire.webserver.productarea.ProductAreaFilter], this is an application interceptor that runs after
 * network interceptors, whose logs will not be attributed to the product area of the endpoint.
 */
internal class ProductAreaInterceptor(
    private val tracer: Tracer,
    private val actionScopedProductArea: ActionScopedOptional<ProductArea>,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val productArea = actionScopedProductArea.getIfInScope()
        if (productArea != null) {
            tracer.activeSpan()?.setProductArea(productArea)
            LoggingMdc.patchLoggingContext(productArea)
        }
        return chain.proceed(chain.args)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val tracer: Tracer,
        private val actionScopedProductArea: ActionScopedOptional<ProductArea>,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ProductAreaInterceptor =
            ProductAreaInterceptor(tracer, actionScopedProductArea)
    }
}
