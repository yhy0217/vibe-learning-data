package com.faire.misk.authentication

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.getProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.CounterMetricLabelsWrapper
import com.faire.core.observability.metrics.withLabelsFrom
import com.faire.misk.authentication.metrics.SessionServiceAllowlistShadowDeniedMetric
import com.faire.misk.authentication.metrics.SessionServiceAllowlistShadowDeniedMetric.Labels
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.security.authz.AccessAnnotationEntry
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.PathPattern

/**
 * Counts calls that the [SessionServiceAllowlist] of an action would deny, without blocking them, so the allowlist can
 * be enforced once no legitimate caller would be denied.
 */
internal class SessionServiceAllowlistShadowInterceptor private constructor(
    private val allowlist: SessionServiceAllowlist,
    private val shadowDeniedMetric: CounterMetricLabelsWrapper<SessionServiceAllowlistShadowDeniedMetric, Long>,
    private val actionScopedCaller: ActionScoped<MiskCaller?>,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val caller = actionScopedCaller.get()
        if (!allowlist.allows(caller)) {
            shadowDeniedMetric.increment(
                Labels.API withValue actionScopedPathPattern.getOrThrow().pattern,
                Labels.CALLER withValue (caller?.let { it.service ?: USER_CALLER } ?: NO_CALLER),
            )
        }

        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        registeredEntries: Set<AccessAnnotationEntry>,
        private val actionScopedCaller: ActionScoped<MiskCaller?>,
        private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
    ) : NetworkInterceptor.Factory {
        private val entriesByAnnotation = registeredEntries.associateBy { it.annotation }

        override fun create(action: Action): NetworkInterceptor? {
            val allowlist = SessionServiceAllowlistResolver.resolve(
                annotations = action.function.annotations,
                entriesByAnnotation = entriesByAnnotation,
            ) ?: return null
            val productArea = action.functionAsJavaMethod?.getProductArea()?.area ?: ProductArea.AUTH

            return SessionServiceAllowlistShadowInterceptor(
                allowlist = allowlist,
                shadowDeniedMetric = SessionServiceAllowlistShadowDeniedMetric.withLabelsFrom(productArea),
                actionScopedCaller = actionScopedCaller,
                actionScopedPathPattern = actionScopedPathPattern,
            )
        }
    }
}

private const val NO_CALLER = "none"
private const val USER_CALLER = "user"
