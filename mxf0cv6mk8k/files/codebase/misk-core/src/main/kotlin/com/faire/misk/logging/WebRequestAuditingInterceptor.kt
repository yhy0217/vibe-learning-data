package com.faire.misk.logging

import com.faire.misk.web.marshall.MarshallerResponseHolder
import com.faire.misk.web.marshall.RequestHolder
import com.faire.webserver.WebRequestAuditOrchestrator
import com.faire.webserver.WebRequestAuditor
import com.faire.webserver.WebRequestOutcome
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.exceptions.ExceptionMapperResolver
import kotlin.reflect.KClass
import kotlin.reflect.full.isSuperclassOf

/**
 * Provides an injectable interceptor for logging request/response pairs for an [Action] via implementations of
 * [WebRequestAuditor].
 *
 * @see com.faire.webserver.filters.WebRequestAuditingFilter for Jersey equivalent
 */
internal class WebRequestAuditingInterceptor private constructor(
    private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
    private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
    private val webRequestAuditOrchestrator: WebRequestAuditOrchestrator,
    private val exceptionMapperResolver: ExceptionMapperResolver,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val stopwatch = Stopwatch.createStarted()
        var exceptionalStatusCodes: StatusCodes? = null
        try {
            chain.proceed(chain.httpCall)
        } catch (th: Throwable) {
            exceptionalStatusCodes = th.toStatusCodes(exceptionMapperResolver)
            throw th
        } finally {
            val requestData = actionScopedRequestHolder.get().request
            val responseData = actionScopedMarshallerResponseHolder.get().response
            val outcome = WebRequestOutcome(
                elapsed = stopwatch.elapsed(),
                statusCode = exceptionalStatusCodes?.http ?: chain.httpCall.statusCode,
            )

            webRequestAuditOrchestrator.audit(requestData, responseData, outcome)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val actionScopedRequestHolder: ActionScoped<RequestHolder>,
        private val actionScopedMarshallerResponseHolder: ActionScoped<MarshallerResponseHolder>,
        private val webRequestAuditOrchestratorFactory: WebRequestAuditOrchestrator.Factory,
        private val exceptionMapperResolver: ExceptionMapperResolver,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor? {
            return webRequestAuditOrchestratorFactory.create(ActionRouteContext(action))?.let { orchestrator ->
                WebRequestAuditingInterceptor(
                    actionScopedRequestHolder = actionScopedRequestHolder,
                    actionScopedMarshallerResponseHolder = actionScopedMarshallerResponseHolder,
                    webRequestAuditOrchestrator = orchestrator,
                    exceptionMapperResolver = exceptionMapperResolver,
                )
            }
        }
    }
}

private data class ActionRouteContext(private val action: Action) : WebRequestAuditor.RouteContext {
    private val function = action.function

    override val requestBodyType: KClass<out Any>? = action.requestType?.classifier as? KClass<out Any>

    override val responseBodyType: KClass<out Any> = action.returnType.classifier as KClass<out Any>

    override fun <A : Annotation> getAnnotation(annotationClass: KClass<A>): A? {
        @Suppress("UNCHECKED_CAST")
        return function.annotations.firstOrNull { annotationClass.isSuperclassOf(it::class) } as? A
    }
}
