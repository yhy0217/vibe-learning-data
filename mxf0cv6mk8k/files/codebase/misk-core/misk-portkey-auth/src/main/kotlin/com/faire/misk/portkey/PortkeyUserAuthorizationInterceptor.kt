package com.faire.misk.portkey

import com.faire.capabilities.RequiredCapabilities
import com.faire.common.mapToSet
import com.faire.core.session.AuthzUtility
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.MiskCaller
import misk.exceptions.UnauthenticatedException
import misk.exceptions.UnauthorizedException
import misk.scope.ActionScoped
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.jvm.javaMethod

/**
 * Enforces optional method-level [RequiredCapabilities] on [PortkeyUserAccess] web actions before the action body
 * executes (for example before `McpStreamManager.withSseChannel` opens an SSE response stream). When
 * [RequiredCapabilities] is omitted, `AccessInterceptor` still enforces [PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER].
 */
internal class PortkeyUserAuthorizationInterceptor internal constructor(
    private val caller: ActionScoped<MiskCaller?>,
    private val authzUtility: AuthzUtility,
    private val requiredCapabilities: Set<String>,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val currentCaller = caller.get() ?: run {
            authzUtility.setAllowed(false)
            throw UnauthenticatedException()
        }
        if (PortkeyUserAuthModule.CAPABILITY_PORTKEY_USER !in currentCaller.capabilities) {
            authzUtility.setAllowed(false)
            throw UnauthorizedException("Caller is not an authenticated Portkey user")
        }

        authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.Capabilities))
        authzUtility.addChecksCapabilities(requiredCapabilities.toList())

        val missing = requiredCapabilities.filterNot { it in currentCaller.capabilities }
        if (missing.isNotEmpty()) {
            authzUtility.addMissingCapabilities(missing)
            authzUtility.setAllowed(false)
            throw UnauthorizedException("Caller is not authorized")
        }

        authzUtility.setAllowed(true)
        return chain.proceed(chain.args)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val caller: ActionScoped<MiskCaller?>,
        private val authzUtility: AuthzUtility,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            if (action.function.findAnnotation<PortkeyUserAccess>() == null) {
                return null
            }

            val receiverClass = (action.function.parameters.firstOrNull()?.type?.classifier as? KClass<*>)?.java
                ?: action.function.javaMethod?.declaringClass
            val classAnnotatedOwner = generateSequence<Class<*>>(receiverClass) { it.superclass }
                .takeWhile { it != Any::class.java }
                .firstOrNull { it.isAnnotationPresent(RequiredCapabilities::class.java) }
            check(classAnnotatedOwner == null) {
                "@RequiredCapabilities on ${classAnnotatedOwner?.simpleName} must be on the @PortkeyUserAccess function, not the class"
            }

            val requiredCapabilities = action.function.findAnnotation<RequiredCapabilities>() ?: return null
            check(requiredCapabilities.requiredCapabilities.isNotEmpty()) {
                "@RequiredCapabilities on @PortkeyUserAccess action ${action.name} must not be empty"
            }

            return PortkeyUserAuthorizationInterceptor(
                caller = caller,
                authzUtility = authzUtility,
                requiredCapabilities = requiredCapabilities.requiredCapabilities.mapToSet { it.name },
            )
        }
    }
}
