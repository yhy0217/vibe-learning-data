package com.faire.misk.concurrency

import com.faire.api.ApiException
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.webserver.concurrency.OperationConcurrencyLimiter
import com.faire.webserver.url_mapping.UrlBinding
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.actions.NotFoundAction
import misk.web.jetty.MeasuredThreadPool
import kotlin.reflect.jvm.javaMethod

private val logger = Logger.getLogger(ProductArea.WEBSERVER)

internal class UrlConcurrencyLimitInterceptor private constructor(
    private val maxThreadPoolSize: Int,
    private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
    private val operationConcurrencyLimiter: OperationConcurrencyLimiter,
) : NetworkInterceptor {
    // Only do expensive reflection once.
    private val notFoundMethod = NotFoundAction::notFound.javaMethod

    override fun intercept(chain: NetworkChain) {
        // Unlike monolith, misk by default installs a catch-all handler.
        val urlBinding = actionScopedUrlBinding.getIfInScope() ?: return chain.proceed(chain.httpCall)
        if (urlBinding.method == notFoundMethod) {
            return chain.proceed(chain.httpCall)
        }

        return try {
            operationConcurrencyLimiter.limitOperationConcurrency(urlBinding.metricsResourceName, maxThreadPoolSize) {
                chain.proceed(chain.httpCall)
            }
        } catch (ex: OperationConcurrencyLimiter.ConcurrencyLimitReachedException) {
            logger.warn("Concurrency limit reached. ${ex.message}")

            throw ApiException.loadShedding("Service is overloaded")
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val threadPool: MeasuredThreadPool,
        private val actionScopedUrlBinding: ActionScopedOptional<UrlBinding>,
        private val operationConcurrencyLimiter: OperationConcurrencyLimiter,
    ) : NetworkInterceptor.Factory {

        override fun create(action: Action): NetworkInterceptor = UrlConcurrencyLimitInterceptor(
            maxThreadPoolSize = threadPool.maxPoolSize(),
            actionScopedUrlBinding = actionScopedUrlBinding,
            operationConcurrencyLimiter = operationConcurrencyLimiter,
        )
    }
}
