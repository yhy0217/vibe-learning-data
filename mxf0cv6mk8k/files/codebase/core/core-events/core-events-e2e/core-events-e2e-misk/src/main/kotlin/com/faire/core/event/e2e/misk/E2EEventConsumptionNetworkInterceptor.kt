package com.faire.core.event.e2e.misk

import com.faire.core.env.ConfigVars
import com.faire.core.event.e2e.E2EEventBusConfigKey
import com.faire.core.event.e2e.E2EEventConsumptionFutureCollector
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import java.time.Duration

/**
 * Provides a misk [NetworkInterceptor] whose sole job is to wrap [Action] calls with a `finally` that calls
 * [E2EEventConsumptionFutureCollector.joinAll]. This adds more consistency to E2E tests ensuring that events are
 * finished being consumed after an API call completes.
 */
@TagProductArea(ProductArea.E2E)
@Singleton
internal class E2EEventConsumptionNetworkInterceptor @Inject internal constructor(
    private val actionScopedE2EEventConsumptionFutureCollector:
    ActionScopedOptional<E2EEventConsumptionFutureCollector>,
    configVars: ConfigVars,
) : NetworkInterceptor {

    private val publishTimeout = Duration.ofMillis(
        configVars.getLong(E2EEventBusConfigKey.E2E_EVENT_BUS_PUBLISH_TIMEOUT_MILLIS),
    )

    override fun intercept(chain: NetworkChain) {
        try {
            chain.proceed(chain.httpCall)
        } finally {
            actionScopedE2EEventConsumptionFutureCollector.getOrThrow()
                .joinAll(publishTimeout)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val interceptor: E2EEventConsumptionNetworkInterceptor,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor {
            return interceptor
        }
    }
}
