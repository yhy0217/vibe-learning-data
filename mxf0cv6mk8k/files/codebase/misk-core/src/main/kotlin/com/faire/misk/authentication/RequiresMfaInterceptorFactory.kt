package com.faire.misk.authentication

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.mfa.MfaAction
import com.faire.core.session.mfa.RequiresMfa
import com.faire.core.session.mfa.RequiresMfaEndpointValidator
import com.faire.core.session.mfa.RequiresMfaEnforcer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.DispatchMechanism
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.PathPattern
import kotlin.reflect.full.findAnnotation

@Singleton
internal class RequiresMfaInterceptorFactory @Inject constructor(
    private val requiresMfaEnforcer: RequiresMfaEnforcer,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
) : NetworkInterceptor.Factory {
    override fun create(action: Action): NetworkInterceptor? {
        val requiresMfa = action.function.findAnnotation<RequiresMfa>() ?: return null
        check(action.dispatchMechanism != DispatchMechanism.GRPC) {
            "${action.name} is a gRPC action, but @RequiresMfa only supports HTTP endpoints"
        }
        RequiresMfaEndpointValidator.validate(
            action = requiresMfa.action,
            endpointName = action.name,
            userSession = action.function.findAnnotation<UserSession>(),
        )
        return RequiresMfaInterceptor(requiresMfa.action)
    }

    private inner class RequiresMfaInterceptor(private val mfaAction: MfaAction) : NetworkInterceptor {
        override fun intercept(chain: NetworkChain) {
            requiresMfaEnforcer.enforce(
                action = mfaAction,
                sessionData = sessionDataProvider.get(),
                api = actionScopedPathPattern.getOrThrow().pattern,
            )
            chain.proceed(chain.httpCall)
        }
    }
}
