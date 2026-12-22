package com.faire.core.event.e2e

import com.faire.core.inject.typeLiteral
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import misk.scope.ActionScopedProviderModule
import java.util.Optional

internal object ActionScopedE2EEventConsumptionFutureCollectorModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindProvider(
            typeLiteral<Optional<E2EEventConsumptionFutureCollector>>(),
            ActionScopedEventFutureCollectorProvider::class,
        )
    }
}

@Singleton
private class ActionScopedEventFutureCollectorProvider @Inject constructor(
    private val provider: Provider<E2EEventConsumptionFutureCollector>,
) : ActionScopedProvider<Optional<E2EEventConsumptionFutureCollector>> {
    override fun get(): Optional<E2EEventConsumptionFutureCollector> {
        return Optional.of(provider.get())
    }
}
