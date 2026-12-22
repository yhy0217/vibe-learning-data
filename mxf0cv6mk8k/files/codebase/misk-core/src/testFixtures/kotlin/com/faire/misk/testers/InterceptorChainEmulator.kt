package com.faire.misk.testers

import com.faire.misk.web.WrappedNetworkInterceptor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.scope.ActionScope
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import misk.web.actions.WebAction
import misk.web.actions.asChain
import kotlin.reflect.KFunction

/**
 * Helper class for handling API call operations shared between BaseServiceTester and BaseUserTester.
 */
@Singleton
class InterceptorChainEmulator @Inject constructor() {
    /**
     * Emulates the interceptor chain for API calls to mirror a real environment.
     * Handles both NetworkInterceptors and ApplicationInterceptors.
     */
    fun emulateInterceptorChainForApiCall(
        webAction: WebAction,
        action: Action,
        kotlinFunction: KFunction<*>,
        args: List<Any?>,
        httpCall: HttpCall,
        actionScope: ActionScope,
        applicationInterceptorFactories: List<ApplicationInterceptor.Factory> = listOf(),
        networkInterceptorFactories: List<NetworkInterceptor.Factory> = listOf(),
    ): Any {
        // Emulate network interceptors by wrapping them for BaseUserTester compatibility
        val networkInterceptors = networkInterceptorFactories.mapNotNull { it.create(action) }
        val wrappedNetworkInterceptors = networkInterceptors.map { WrappedNetworkInterceptor(action, it) }

        // Emulate application interceptors
        val applicationInterceptors = wrappedNetworkInterceptors + applicationInterceptorFactories
            .mapNotNull { it.create(action) }

        // Target needs to be part of the arguments
        return webAction.asChain(
            function = kotlinFunction,
            args = args,
            interceptors = applicationInterceptors,
            httpCall = httpCall,
            scope = actionScope,
        ).proceed(args)
    }
}
