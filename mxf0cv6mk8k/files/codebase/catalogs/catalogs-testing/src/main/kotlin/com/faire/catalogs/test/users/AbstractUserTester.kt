package com.faire.catalogs.test.users

import com.faire.brand.updateUser
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.LocaleSpecificWireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.service.ServiceException
import com.faire.webserver.EndpointExceptionWrapper
import com.faire.webserver.exception.ServiceExceptionConverter
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.ApplicationInterceptor
import misk.scope.ActionScope
import java.lang.reflect.InvocationTargetException
import javax.ws.rs.core.Response

abstract class AbstractUserTester : BaseUserTester() {
    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    override val requestInformationProvider: TestActionScopedRequestInformationProvider
        get() = actionScopedRequestInformationProvider

    @Inject
    override lateinit var actionScope: ActionScope

    @Inject
    override lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    override lateinit var interceptorChainEmulator: InterceptorChainEmulator

    // Run the same application interceptors the real server applies (input validation, product-area/kinesis
    // recording, ...) so tester-driven endpoint calls exercise them; BaseUserTester defaults to an empty list.
    @Inject
    private lateinit var injectedApplicationInterceptorFactories: @JvmSuppressWildcards Set<ApplicationInterceptor.Factory>

    override val applicationInterceptorFactories: List<ApplicationInterceptor.Factory>
        get() = injectedApplicationInterceptorFactories.toList()

    @Inject
    override lateinit var webActionResponseMarshaller: WebActionResponseMarshaller

    @Inject
    override lateinit var injectorProvider: Provider<Injector>

    @Inject
    private lateinit var serviceExceptionConverter: ServiceExceptionConverter

    @Inject
    lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    lateinit var transactor: Transactor

    @Inject
    lateinit var localeSpecificWireAdapterFactory: LocaleSpecificWireAdapter.Factory

    abstract val basicUser: BasicUser

    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    override fun setSessionData(): SessionData {
        return sessionDataProvider.set(
            user = basicUser,
            isEmployeeImpersonating = basicUser.isEmployee == true,
        )
    }

    override fun maybeRemapException(e: InvocationTargetException): Throwable {
        val targetException = e.targetException
        if (targetException !is ServiceException) {
            return targetException
        }

        // TODO(robert.ma): Do not use Jersey response here.
        val apiError = serviceExceptionConverter.toApiError(targetException)
        val response = Response.status(apiError.statusCode!!).entity(apiError).build()

        throw EndpointExceptionWrapper(targetException, response)
    }

    fun setLocale(localeKey: LocaleKey) {
        serviceEventFixture.updateUser(userToken = basicUser.token!!.toToken()) { event ->
            event.copy(
                localeKey = localeKey,
            )
        }
        this.localeKey = localeKey
    }

    fun <T> inSession(block: () -> T): T {
        setSessionData()
        return try {
            block()
        } finally {
            sessionDataProvider.remove()
        }
    }
}
