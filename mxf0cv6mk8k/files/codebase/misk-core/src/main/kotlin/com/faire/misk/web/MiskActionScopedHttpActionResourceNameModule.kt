package com.faire.misk.web

import com.faire.common.nullIfEmpty
import com.faire.core.inject.typeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider
import misk.scope.ActionScopedProviderModule
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

internal object MiskActionScopedHttpActionResourceNameModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        bindProvider(
            type = typeLiteral<HttpActionResourceNameContainer?>(),
            providerType = HttpActionResourceNameContainerProvider::class,
        )
    }
}

@Singleton
private class HttpActionResourceNameContainerProvider @Inject constructor(
    private val actionScopedAction: ActionScoped<Optional<Action>>,
) : ActionScopedProvider<HttpActionResourceNameContainer?> {
    override fun get(): HttpActionResourceNameContainer? {
        val action = this.actionScopedAction.get().getOrNull() ?: return null

        val javaClassName = action.functionAsJavaMethod?.declaringClass?.simpleName?.nullIfEmpty() ?: "anonymous"
        return HttpActionResourceNameContainer("$javaClassName#${action.function.name}")
    }
}
