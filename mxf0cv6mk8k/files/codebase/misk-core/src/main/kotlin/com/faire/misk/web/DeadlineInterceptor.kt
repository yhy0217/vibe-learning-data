package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.deadline.DeadlineProvider
import com.faire.webserver.url_mapping.UrlBinding
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

// Do NOT log in this interceptor! This is before other logging interceptors so we don't have any context here.

internal class DeadlineInterceptor private constructor(
    private val urlBinding: ActionScopedOptional<UrlBinding>,
    private val deadlineProvider: DeadlineProvider,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        deadlineProvider.setFromTimeoutHeaderValue(
            annotation = urlBinding.getIfInScope()?.deadline,
            timeoutHeaderValue = chain.httpCall.requestHeaders[DeadlineProvider.TIMEOUT_OVERRIDE_HEADER_NAME],
        )
        try {
            chain.proceed(chain.httpCall)
        } finally {
            deadlineProvider.remove()
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val urlBinding: ActionScopedOptional<UrlBinding>,
        private val deadlineProvider: DeadlineProvider,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): DeadlineInterceptor {
            return DeadlineInterceptor(
                urlBinding,
                deadlineProvider,
            )
        }
    }
}
