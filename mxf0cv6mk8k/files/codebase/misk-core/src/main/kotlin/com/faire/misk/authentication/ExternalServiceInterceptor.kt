package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.core.session.AuthzUtility
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceSession
import com.faire.core.session.ExternalServiceSessionData
import com.faire.core.session.ExternalServiceSessionProvider
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import org.slf4j.MDC
import kotlin.reflect.full.findAnnotation

/**
 * Checks that the currently authenticatd user
 * Check to see if the incoming request is from an allowed external service that knows its shared secret. If this is
 * true, populate the external service session information add some additional diagnostic details.
 *
 * This external service information will be used later during authentication by [ExternalServiceAuthenticator].
 */
internal class ExternalServiceInterceptor(
    private val authzUtility: AuthzUtility,
    private val externalServiceSessionProvider: ExternalServiceSessionProvider,
    private val allowedServices: Map<String, ExternalServiceName>,
    private val caller: ActionScoped<MiskCaller?>,
    private val tracer: Tracer,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.ExternalService))

        // Make sure the service session is cleared when the request starts.
        externalServiceSessionProvider.remove()

        val externalServiceName = caller.get()?.service?.let { allowedServices[it] }
        authzUtility.setAllowed(externalServiceName != null)

        if (externalServiceName == null) {
            throw ApiException.forbidden()
        }

        // Save the session data in the thread local for the current request.
        externalServiceSessionProvider.set(ExternalServiceSessionData(externalServiceName))

        // Annotate the HTTP request trace with pertinent session information.
        populateDiagnosticContexts(externalServiceName)

        chain.proceed(chain.httpCall)
    }

    // Add external service session information to the HTTP request spans and logs.
    private fun populateDiagnosticContexts(externalServiceName: ExternalServiceName) {
        val span = tracer.activeSpan()

        val sessionContext = mapOf(
            "session.external_service" to externalServiceName.name,
        )

        for ((key, value) in sessionContext) {
            MDC.put(key, value)
            span?.setTag(key, value)
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val authzUtility: AuthzUtility,
        private val externalServiceSessionProvider: ExternalServiceSessionProvider,
        private val caller: ActionScoped<MiskCaller?>,
        private val tracer: Tracer,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor? {
            val allowedServices = action.function.findAnnotation<ExternalServiceSession>()?.allowedServices ?: return null

            return ExternalServiceInterceptor(
                authzUtility = authzUtility,
                externalServiceSessionProvider = externalServiceSessionProvider,
                allowedServices = allowedServices.associateBy { it.name },
                caller = caller,
                tracer = tracer,
            )
        }
    }
}
