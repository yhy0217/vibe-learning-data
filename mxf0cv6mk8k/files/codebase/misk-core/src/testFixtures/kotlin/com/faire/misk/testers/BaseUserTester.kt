package com.faire.misk.testers

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.ACCEPT_CURRENCY_HEADER_NAME
import com.faire.core.session.SessionData
import com.faire.core.session.SessionToken
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.seedMap
import com.faire.core.session.toSeedData
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.proto.data.UserRole
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.Provider
import javassist.util.proxy.ProxyFactory
import misk.ApplicationInterceptor
import misk.asAction
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.web.FakeHttpCall
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import misk.web.actions.WebAction
import okhttp3.Headers
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.lang.reflect.InvocationTargetException
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.jvm.kotlinFunction

/** Special case for [com.faire.web_proxy.ProxyRequestAction#proxyGetRequest]. */
private val IGNORE_PROXY_REQUEST_ACTION_NAMES = setOf(
    "proxyGetRequest",
    "proxyPostRequest",
    "proxyPutRequest",
    "proxyPatchRequest",
    "proxyDeleteRequest",
)

/**
 * Base user tester used to define a "user" in Misk services.
 *
 * @param headers Base headers used in every request.
 */
abstract class BaseUserTester(
    private val headers: Headers = Headers.Builder().build(),
) : AuthenticatedTester {
    protected abstract val actionScope: ActionScope
    protected abstract val sessionDataProvider: TestSessionDataProvider
    protected abstract val requestInformationProvider: TestActionScopedRequestInformationProvider
    protected open val applicationInterceptorFactories: List<ApplicationInterceptor.Factory> = listOf()
    protected open val networkInterceptorFactories: List<NetworkInterceptor.Factory> = listOf()
    protected abstract val interceptorChainEmulator: InterceptorChainEmulator
    protected abstract val webActionResponseMarshaller: WebActionResponseMarshaller
    protected abstract val injectorProvider: Provider<Injector>

    abstract val userToken: Token<USER>

    private val capabilitiesClient: FakeCapabilitiesClient by lazy {
        injectorProvider.get().getInstance(FakeCapabilitiesClient::class.java)
    }

    var localeKey: LocaleKey? = null
    var currencyOverride: CurrencyUnit? = null

    // This should act as a 'flag' when a session data is needed in a 'wrapAuthenticated' object's function call,
    // instead of trying to get it directly from the Provider
    val USE_CURRENT_SESSION_DATA = ArgsPlaceholders.currentSessionDataPlaceholder

    /**
     * Returns if the [SessionData] if it was set, otherwise returns null.
     */
    protected abstract fun setSessionData(): SessionData?

    protected open fun extraSeedData(): Map<Key<*>, Any?> = mapOf()

    /** Provides an instance cache for actions that are authenticated. */
    private val authenticatedActions: ConcurrentHashMap<Key<out WebAction>, WebAction> = ConcurrentHashMap()

    fun addCapabilities(capabilities: Set<CapabilityEnum>) {
        capabilitiesClient.setUserCapabilities(
            userToken,
            capabilitiesClient.getCapabilities(userToken).union(capabilities),
        )
    }

    fun addCapability(capability: CapabilityEnum) {
        addCapabilities(setOf(capability))
    }

    fun removeCapabilities(capabilities: Set<CapabilityEnum>) {
        capabilitiesClient.setUserCapabilities(
            userToken,
            capabilitiesClient.getCapabilities(userToken).minus(capabilities),
        )
    }

    fun removeCapability(capability: CapabilityEnum) {
        removeCapabilities(setOf(capability))
    }

    fun setCapabilities(capabilities: Set<CapabilityEnum>) {
        capabilitiesClient.setUserCapabilities(
            userToken,
            capabilities,
        )
    }

    fun setCapability(capability: CapabilityEnum) {
        setCapabilities(setOf(capability))
    }

    fun <T> withCapabilitiesAdded(capabilities: Set<CapabilityEnum>, inner: () -> T): T {
        val capabilitiesToTempAdd = capabilities.minus(
            capabilitiesClient.getCapabilities(userToken),
        )

        if (capabilitiesToTempAdd.isNotEmpty()) {
            addCapabilities(capabilitiesToTempAdd)
        }
        val result = inner()
        if (capabilitiesToTempAdd.isNotEmpty()) {
            removeCapabilities(capabilitiesToTempAdd)
        }
        return result
    }

    fun <T> withCapabilityAdded(capability: CapabilityEnum, inner: () -> T): T {
        return withCapabilitiesAdded(setOf(capability), inner)
    }

    fun <T> withCapabilitiesRemoved(capabilities: Set<CapabilityEnum>, inner: () -> T): T {
        val capabilitiesToTempRemove = capabilitiesClient
            .getCapabilities(userToken)
            .intersect(capabilities)

        if (capabilitiesToTempRemove.isNotEmpty()) {
            removeCapabilities(capabilitiesToTempRemove)
        }
        val result = inner()
        if (capabilitiesToTempRemove.isNotEmpty()) {
            addCapabilities(capabilitiesToTempRemove)
        }
        return result
    }

    fun <T> withCapabilityRemoved(capability: CapabilityEnum, inner: () -> T): T {
        return withCapabilitiesRemoved(setOf(capability), inner)
    }

    fun <T> withCapabilities(capabilities: Set<CapabilityEnum>, inner: () -> T): T {
        val priorCapabilities = capabilitiesClient.getCapabilities(userToken)
        setCapabilities(capabilities)
        val result = inner()
        setCapabilities(priorCapabilities)
        return result
    }

    fun <T> withCapability(capability: CapabilityEnum, inner: () -> T): T {
        return withCapabilities(setOf(capability), inner)
    }

    override fun <T : Any> wrapAuthenticated(target: T): T {
        val factory = ProxyFactory()
        val targetClassSimpleName = target::class.simpleName
        // If the class has been enhanced by Guice, we need to use the original class as the factory superclass
        factory.superclass = if (targetClassSimpleName != null && "EnhancerByGuice" in targetClassSimpleName) {
            target::class.java.superclass
        } else {
            target::class.java
        }
        factory.setFilter(SkipFinalizeMethodFilter)
        // Use ThreadLocal to track nested calls per-thread to avoid race conditions
        // when the proxy is invoked from multiple threads (e.g., SSE streaming on executor threads)
        val isAlreadyInMethodCall = ThreadLocal.withInitial { false }
        return factory.create(emptyArray(), emptyArray()) { _, method, _, args ->
            // If we're already in a method call, the original method probably called another method on the same instance
            // We're already in an ActionScope at this point, so we can just call the method like normal
            if (isAlreadyInMethodCall.get()) {
                method.invoke(target, *args)
            } else {
                val overrideHeaders = requestInformationProvider.overrideHeaders
                try {
                    isAlreadyInMethodCall.set(true)
                    val sessionData = setSessionData()

                    val finalArgs = processArgs(args, sessionData)

                    if (currencyOverride != null) {
                        requestInformationProvider.setOverrideHeader(ACCEPT_CURRENCY_HEADER_NAME, currencyOverride!!.code)
                    }
                    val requestInformation = requestInformationProvider.get()

                    val dispatchMechanism = method.kotlinFunction?.dispatchMechanism
                    val action = if (dispatchMechanism != null) {
                        method.kotlinFunction?.asAction(dispatchMechanism)
                    } else {
                        null
                    }

                    val pathPattern = method.kotlinFunction?.pathPattern

                    val httpCall = FakeHttpCall(
                        requestHeaders = headers.newBuilder().addAll(requestInformationProvider.overrideHeaders).build(),
                    )

                    actionScope.create(
                        mapOf(
                            seedMapEntry<HttpCall>(httpCall),
                            seedMapEntry<Optional<HttpCall>>(Optional.of(httpCall)),
                            seedMapEntry(Optional.ofNullable(action)),
                            seedMapEntry(Optional.ofNullable(pathPattern)),
                            seedMapEntry(Optional.ofNullable(sessionData)),
                            seedMapEntry(Optional.empty<ProductArea>()),
                        ).filterNotNullValues() +
                            localeKey?.seedMap().orEmpty() +
                            requestInformation.toSeedData() +
                            extraSeedData(),
                    ).inScope {
                        val result = if (dispatchMechanism != null && target is WebAction) {
                            interceptorChainEmulator.emulateInterceptorChainForApiCall(
                                webAction = target,
                                action = action!!,
                                kotlinFunction = method.kotlinFunction!!,
                                args = finalArgs.toList(),
                                httpCall = httpCall,
                                actionScope = actionScope,
                                applicationInterceptorFactories = applicationInterceptorFactories,
                                networkInterceptorFactories = networkInterceptorFactories,
                            )
                        } else {
                            method.invoke(target, *finalArgs)
                        }
                        // If the dispatch mechanism is non-null then it means the method is part of an API and we should run the
                        // response through the marshaller/unmarshallers to mirror a real environment
                        if (dispatchMechanism != null && !IGNORE_PROXY_REQUEST_ACTION_NAMES.contains(method.name)) {
                            webActionResponseMarshaller.marshalAndUnmarshal(
                                o = result,
                                headers = headers,
                                action = action,
                                type = method.kotlinFunction!!.returnType,
                            )
                        } else {
                            result
                        }
                    }
                } catch (e: InvocationTargetException) {
                    throw maybeRemapException(e)
                } finally {
                    requestInformationProvider.overrideHeaders = overrideHeaders
                    sessionDataProvider.remove()
                    isAlreadyInMethodCall.set(false)
                }
            }
        } as T
    }

    inline fun <reified ACTION : WebAction> action(): ACTION {
        return action(keyOf<ACTION>())
    }

    fun <ACTION : WebAction> action(key: Key<ACTION>): ACTION {
        val action = authenticatedActions.getOrPut(key) {
            val action = injectorProvider.get().getInstance(key)
            wrapAuthenticated(action)
        }

        @Suppress("UNCHECKED_CAST") // This is kept safe by `key`
        return action as ACTION
    }

    /**
     * Lets a service remap exceptions that are thrown from API calls.  For example, maybe you want to use a
     * [ServiceExceptionMapper].
     */
    protected open fun maybeRemapException(e: InvocationTargetException): Throwable {
        return e.targetException
    }

    private fun processArgs(args: Array<Any>, sessionData: SessionData?): Array<Any?> {
        return args.map { arg ->
            when (arg) {
                USE_CURRENT_SESSION_DATA -> sessionData
                else -> arg
            }
        }.toTypedArray()
    }
}

private object ArgsPlaceholders {
    val currentSessionDataPlaceholder = object : SessionData {
        @Deprecated("Use class type instead")
        override val type: SessionData.SessionType
            get() = throwImproperObjectUsageException()
        override val userSessionToken: SessionToken
            get() = throwImproperObjectUsageException()
        override val signupSessionToken: SessionToken?
            get() = throwImproperObjectUsageException()
        override val userToken: Token<USER>
            get() = throwImproperObjectUsageException()
        override val accountUserToken: Token<ACCOUNT_USER>
            get() = throwImproperObjectUsageException()

        @Deprecated("Use userSessionToken instead")
        override val userSessionId: Id<*>
            get() = throwImproperObjectUsageException()

        @Deprecated("Use userToken instead")
        override val userId: Id<*>
            get() = throwImproperObjectUsageException()

        @Deprecated("Use impersonatorToken instead")
        override val impersonatorId: Id<*>
            get() = throwImproperObjectUsageException()

        @Deprecated("Use retailerToken instead")
        override val retailerId: Id<*>
            get() = throwImproperObjectUsageException()

        @Deprecated("Use brandToken instead")
        override val brandId: Id<*>
            get() = throwImproperObjectUsageException()
        override val visitId: String
            get() = throwImproperObjectUsageException()

        @Deprecated("Use CapabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow instead")
        override val userRoles: Set<UserRole>
            get() = throwImproperObjectUsageException()
        override val retailerToken: Token<RETAILER>
            get() = throwImproperObjectUsageException()
        override val brandToken: Token<BRAND>
            get() = throwImproperObjectUsageException()
        override val impersonatorToken: Token<USER>
            get() = throwImproperObjectUsageException()
        override val isEmployeeImpersonating: Boolean
            get() = throwImproperObjectUsageException()

        override val userLocaleKey: LocaleKey
            get() = throwImproperObjectUsageException()
        override val editingAsBrandToken: Token<BRAND>
            get() = throwImproperObjectUsageException()

        @Deprecated("Do no use session ids, use tokens instead")
        override val signUpSessionId: Id<*>
            get() = throwImproperObjectUsageException()
        override val createdAt: DateTime?
            get() = throwImproperObjectUsageException()
    }

    private fun throwImproperObjectUsageException(): Nothing =
        throw IllegalStateException(
            "Improper placeholder object usage. " +
                "This session data shall not be accessed at any case as it's a template only object.",
        )
}
