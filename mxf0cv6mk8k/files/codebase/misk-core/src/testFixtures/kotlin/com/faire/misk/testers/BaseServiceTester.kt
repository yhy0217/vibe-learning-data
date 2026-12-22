package com.faire.misk.testers

import com.faire.core.http.InternalServicesUtils
import com.faire.core.inject.seedMapEntry
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.toSeedData
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.Provider
import jakarta.inject.Inject
import javassist.util.proxy.ProxyFactory
import javassist.util.proxy.ProxyObject
import misk.ApplicationInterceptor
import misk.MiskCaller
import misk.asAction
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.web.FakeHttpCall
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.MediaType
import org.objenesis.ObjenesisStd
import java.lang.reflect.InvocationTargetException
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.jvm.kotlinFunction

abstract class BaseServiceTester : AuthenticatedTester {
    protected abstract val actionScope: ActionScope
    protected abstract val sessionDataProvider: TestSessionDataProvider
    protected abstract val requestInformationProvider: TestActionScopedRequestInformationProvider
    protected open val applicationInterceptorFactories: List<ApplicationInterceptor.Factory> = listOf()
    protected open val networkInterceptorFactories: List<NetworkInterceptor.Factory> = listOf()
    protected abstract val interceptorChainEmulator: InterceptorChainEmulator
    protected abstract val webActionResponseMarshaller: WebActionResponseMarshaller

    protected abstract val serviceName: String
    protected open val mediaType: MediaType = MediaTypes.APPLICATION_PROTOBUF_MEDIA_TYPE

    private val headers
        get() = Headers.headersOf(InternalServicesUtils.SERVICE_HEADER, serviceName)

    @Inject
    private lateinit var injectorProvider: Provider<Injector>

    /** Provides an instance cache for actions that are authenticated. */
    private val authenticatedActions: ConcurrentHashMap<Key<out WebAction>, WebAction> = ConcurrentHashMap()

    override fun <T : Any> wrapAuthenticated(target: T): T {
        val factory = ProxyFactory()
        factory.superclass = target::class.java
        factory.setFilter(SkipFinalizeMethodFilter)
        var isAlreadyInMethodCall = false

        // The proxy instantiated below never runs `target`'s own constructor logic (every method
        // call is delegated to `target` via the handler lambda instead), so it is instantiated via
        // Objenesis, which allocates the object without invoking any constructor. Calling the real
        // constructor here — as ProxyFactory#create(Class[], Object[]) does — would require values
        // for every constructor parameter, including ones a constructor-injected class declares as
        // non-null, which Kotlin enforces with a runtime null check.
        val proxy = ObjenesisStd().newInstance(factory.createClass()) as ProxyObject

        proxy.setHandler { _, method, _, args ->
            // If we're already in a method call, the original method probably called another method on the same instance
            // We're already in an ActionScope at this point, so we can just call the method like normal
            if (isAlreadyInMethodCall) {
                method.invoke(target, *args)
            } else {
                val originalHeaders = requestInformationProvider.overrideHeaders
                try {
                    isAlreadyInMethodCall = true

                    val dispatchMechanism = method.kotlinFunction?.dispatchMechanism
                    val action = if (dispatchMechanism != null) {
                        method.kotlinFunction?.asAction(dispatchMechanism)
                    } else {
                        null
                    }
                    val pathPattern = method.kotlinFunction?.pathPattern

                    for ((headerKey, headerValue) in headers) {
                        requestInformationProvider.setOverrideHeader(headerKey, headerValue)
                    }
                    val httpCall = FakeHttpCall(requestHeaders = requestInformationProvider.overrideHeaders)

                    actionScope.create(
                        mapOf(
                            seedMapEntry<HttpCall>(httpCall),
                            seedMapEntry<Optional<HttpCall>>(Optional.of(httpCall)),
                            seedMapEntry(Optional.ofNullable(action)),
                            seedMapEntry(Optional.ofNullable(pathPattern)),
                            seedMapEntry(MiskCaller(service = serviceName)),
                        ) + requestInformationProvider.get().toSeedData(),
                    ).inScope {
                        val result = if (dispatchMechanism != null && target is WebAction) {
                            interceptorChainEmulator.emulateInterceptorChainForApiCall(
                                webAction = target,
                                action = action!!,
                                kotlinFunction = method.kotlinFunction!!,
                                args = args.toList(),
                                httpCall = httpCall,
                                actionScope = actionScope,
                                applicationInterceptorFactories = applicationInterceptorFactories,
                                networkInterceptorFactories = networkInterceptorFactories,
                            )
                        } else {
                            method.invoke(target, *args)
                        }
                        // If the dispatch mechanism is non-null then it means the method is part of an API and we should run the
                        // response through the marshaller/unmarshallers to mirror a real environment
                        if (dispatchMechanism != null) {
                            webActionResponseMarshaller.marshalAndUnmarshal(
                                o = result,
                                headers = headers,
                                action = action,
                                type = method.kotlinFunction!!.returnType,
                                overrideContentType = mediaType,
                            )
                        } else {
                            result
                        }
                    }
                } catch (e: InvocationTargetException) {
                    throw e.targetException
                } finally {
                    requestInformationProvider.overrideHeaders = originalHeaders
                    isAlreadyInMethodCall = false
                }
            }
        }

        return proxy as T
    }

    inline fun <reified SERVICE : WebAction> service(): SERVICE {
        return service(keyOf<SERVICE>())
    }

    fun <SERVICE : WebAction> service(key: Key<SERVICE>): SERVICE {
        val action = authenticatedActions.getOrPut(key) {
            val action = injectorProvider.get().getInstance(key)
            wrapAuthenticated(action)
        }

        @Suppress("UNCHECKED_CAST") // This is kept safe by `key`
        return action as SERVICE
    }
}
