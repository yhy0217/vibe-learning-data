package com.faire.misk.web

import com.faire.core.inject.ActionScopedOptional
import com.faire.misk.logging.MiskQueryParamRedactorModule
import com.faire.priority.ActionScopedEndpointPriorityModule
import com.faire.webserver.url_mapping.UrlBinding
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.Action
import misk.scope.ActionScopedProvider
import misk.scope.ActionScopedProviderModule
import misk.web.HttpCall
import misk.web.PathPattern
import java.util.Optional

object MiskActionScopedUrlBindingModule : ActionScopedProviderModule() {
    override fun configureProviders() {
        install(ActionScopedEndpointPriorityModule)
        install(MiskQueryParamRedactorModule)

        bindProvider(
            type = object : TypeLiteral<Optional<UrlBinding>>() {},
            providerType = ActionScopedUrlBindingProvider::class,
        )
    }
}

private class ActionScopedUrlBindingProvider @Inject constructor(
    private val actionScopedAction: ActionScopedOptional<Action>,
    private val actionScopedHttpCall: ActionScopedOptional<HttpCall>,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
) : ActionScopedProvider<Optional<UrlBinding>> {
    override fun get(): Optional<UrlBinding> {
        val action = actionScopedAction.getIfInScope() ?: return Optional.empty()
        val httpCall = actionScopedHttpCall.getIfInScope() ?: return Optional.empty()
        val javaMethod = action.functionAsJavaMethod
            ?: throw IllegalStateException("Can't convert ${action.function.name} to Java Method")

        return Optional.of(
            UrlBinding(
                httpMethod = httpCall.dispatchMechanism.method,
                method = javaMethod,
                templatedPath = actionScopedPathPattern.getOrThrow().pattern,
            ),
        )
    }
}
