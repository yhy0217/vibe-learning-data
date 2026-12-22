package com.faire.misk.testers

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.misk.TestMiskCoreModule
import com.faire.testing.OpenForTesting
import com.google.inject.Injector
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import javax.ws.rs.core.MediaType as JaxRsMediaType

@MiskTest(startService = false)
@TagProductArea(ProductArea.WEBSERVER)
internal class BaseTesterTest {
    @MiskTestModule
    private val module = Modules.override(TestMiskCoreModule()).with(TestSessionDataProviderModule())

    @Inject
    private lateinit var userTesterFactory: UserTester.Factory

    @Inject
    private lateinit var serviceTesterFactory: ServiceTester.Factory

    private val networkInterceptor = TestNetworkInterceptor()
    private val applicationInterceptor = TestApplicationInterceptor()

    private lateinit var userTester: UserTester
    private lateinit var serviceTester: ServiceTester

    @BeforeEach
    fun setup() {
        this.userTester = userTesterFactory.create(
            listOf(applicationInterceptor),
            listOf(networkInterceptor),
        )
        this.serviceTester = serviceTesterFactory.create(
            listOf(applicationInterceptor),
            listOf(networkInterceptor),
        )
    }

    @Test
    fun `user tester will invoke provided network and application interceptors`() {
        userTester.testAction.noThrow()

        assertThat(networkInterceptor.invoked).isTrue()
        assertThat(applicationInterceptor.invoked).isTrue()
    }

    @Test
    fun `user tester will invoke provided network and application interceptors on implemented actions`() {
        userTester.testAction.overridden()

        assertThat(networkInterceptor.invoked).isTrue()
        assertThat(applicationInterceptor.invoked).isTrue()
    }

    @Test
    fun `user and service tester proxies do not override finalize`() {
        assertThat(userTester.testAction::class.java.declaredMethods.map { it.name }).doesNotContain("finalize")
        assertThat(serviceTester.testAction::class.java.declaredMethods.map { it.name }).doesNotContain("finalize")
    }

    @Test
    fun `service tester will invoke provided network and application interceptors`() {
        serviceTester.testAction.noThrow()

        assertThat(networkInterceptor.invoked).isTrue()
        assertThat(applicationInterceptor.invoked).isTrue()
    }

    @Test
    fun `service tester will invoke provided network and application interceptors on implemented actions`() {
        serviceTester.testAction.overridden()

        assertThat(networkInterceptor.invoked).isTrue()
        assertThat(applicationInterceptor.invoked).isTrue()
    }

    @Test
    fun `network interceptors and application interceptors will run in the defined order for user tester`() {
        val networkInterceptor1 = TestNetworkInterceptor(
            name = "networkInterceptor1",
        )
        val networkInterceptor2 = TestNetworkInterceptor(
            name = "networkInterceptor2",
            previousInterceptor = networkInterceptor1,
        )
        val applicationInterceptor1 = TestApplicationInterceptor(
            name = "applicationInterceptor1",
            previousInterceptor = networkInterceptor2,
        )
        val applicationInterceptor2 = TestApplicationInterceptor(
            name = "applicationInterceptor2",
            previousInterceptor = applicationInterceptor1,
        )

        val userTester = userTesterFactory.create(
            listOf(applicationInterceptor1, applicationInterceptor2),
            listOf(networkInterceptor1, networkInterceptor2),
        )

        assertDoesNotThrow {
            userTester.testAction.noThrow()
        }
        assertThat(networkInterceptor1.invoked).isTrue()
        assertThat(networkInterceptor2.invoked).isTrue()
        assertThat(applicationInterceptor1.invoked).isTrue()
        assertThat(applicationInterceptor2.invoked).isTrue()
    }

    @Test
    fun `application interceptors will run in the defined order for service tester`() {
        val networkInterceptor1 = TestNetworkInterceptor(
            name = "networkInterceptor1",
        )
        val networkInterceptor2 = TestNetworkInterceptor(
            name = "networkInterceptor2",
            previousInterceptor = networkInterceptor1,
        )
        val applicationInterceptor1 = TestApplicationInterceptor(
            name = "applicationInterceptor1",
            previousInterceptor = networkInterceptor2,
        )
        val applicationInterceptor2 = TestApplicationInterceptor(
            name = "applicationInterceptor2",
            previousInterceptor = applicationInterceptor1,
        )

        val serviceTester = serviceTesterFactory.create(
            listOf(applicationInterceptor1, applicationInterceptor2),
            listOf(networkInterceptor1, networkInterceptor2),
        )

        assertDoesNotThrow {
            serviceTester.testAction.noThrow()
        }
        assertThat(networkInterceptor1.invoked).isTrue()
        assertThat(networkInterceptor2.invoked).isTrue()
        assertThat(applicationInterceptor1.invoked).isTrue()
        assertThat(applicationInterceptor2.invoked).isTrue()
    }

    private class UserTester(
        factory: Factory,
        override val applicationInterceptorFactories: List<ApplicationInterceptor.Factory>,
        override val networkInterceptorFactories: List<NetworkInterceptor.Factory>,
    ) : BaseUserTester() {
        override val actionScope = factory.actionScope
        override val sessionDataProvider = factory.sessionDataProvider
        override val requestInformationProvider = factory.requestScopedRequestInformationProvider
        override val interceptorChainEmulator = factory.interceptorChainEmulator
        override val webActionResponseMarshaller = factory.webActionResponseMarshaller
        override val injectorProvider = factory.injectorProvider
        override val userToken: Token<USER> = Token.generate()

        override fun setSessionData(): SessionData? = null

        val testAction = wrapAuthenticated(factory.testAction)

        @Singleton
        class Factory @Inject internal constructor(
            val actionScope: ActionScope,
            val sessionDataProvider: TestSessionDataProvider,
            val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
            val interceptorChainEmulator: InterceptorChainEmulator,
            val webActionResponseMarshaller: WebActionResponseMarshaller,
            val injectorProvider: Provider<Injector>,
            val testAction: TestAction,
        ) {
            fun create(
                applicationInterceptors: List<ApplicationInterceptor>,
                networkInterceptors: List<NetworkInterceptor>,
            ): UserTester {
                // Convert the interceptors to fake factories
                val applicationInterceptorFactories = applicationInterceptors.map { instance ->
                    object : ApplicationInterceptor.Factory {
                        override fun create(action: Action): ApplicationInterceptor {
                            return instance
                        }
                    }
                }
                val networkInterceptorFactories = networkInterceptors.map { instance ->
                    object : NetworkInterceptor.Factory {
                        override fun create(action: Action): NetworkInterceptor {
                            return instance
                        }
                    }
                }

                return UserTester(this, applicationInterceptorFactories, networkInterceptorFactories)
            }
        }
    }

    private class ServiceTester(
        factory: Factory,
        override val applicationInterceptorFactories: List<ApplicationInterceptor.Factory>,
        override val networkInterceptorFactories: List<NetworkInterceptor.Factory>,
    ) : BaseServiceTester() {
        override val actionScope = factory.actionScope
        override val sessionDataProvider = factory.sessionDataProvider
        override val requestInformationProvider = factory.requestScopedRequestInformationProvider
        override val interceptorChainEmulator = factory.interceptorChainEmulator
        override val webActionResponseMarshaller = factory.webActionResponseMarshaller
        override val serviceName = "test-service"
        override val mediaType: MediaType = MediaTypes.APPLICATION_JSON_MEDIA_TYPE

        val testAction = wrapAuthenticated(factory.testAction)

        @Singleton
        class Factory @Inject internal constructor(
            val actionScope: ActionScope,
            val sessionDataProvider: TestSessionDataProvider,
            val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
            val interceptorChainEmulator: InterceptorChainEmulator,
            val webActionResponseMarshaller: WebActionResponseMarshaller,
            val injectorProvider: Provider<Injector>,
            val testAction: TestAction,
        ) {
            fun create(
                applicationInterceptors: List<ApplicationInterceptor>,
                networkInterceptors: List<NetworkInterceptor>,
            ): ServiceTester {
                // Convert the interceptors to fake factories
                val applicationInterceptorFactories = applicationInterceptors.map { instance ->
                    object : ApplicationInterceptor.Factory {
                        override fun create(action: Action): ApplicationInterceptor {
                            return instance
                        }
                    }
                }
                val networkInterceptorFactories = networkInterceptors.map { instance ->
                    object : NetworkInterceptor.Factory {
                        override fun create(action: Action): NetworkInterceptor {
                            return instance
                        }
                    }
                }

                return ServiceTester(this, applicationInterceptorFactories, networkInterceptorFactories)
            }
        }
    }

    private interface TestInterceptor {
        val name: String
        val invoked: Boolean
        val previousInterceptor: TestInterceptor?
    }

    private class TestNetworkInterceptor(
        override var name: String = TestNetworkInterceptor::class.simpleName!!,
        override var invoked: Boolean = false,
        override var previousInterceptor: TestInterceptor? = null,
    ) : NetworkInterceptor, TestInterceptor {
        override fun intercept(chain: NetworkChain) {
            invoked = true

            val prev = previousInterceptor
            if (prev != null) {
                assertThat(prev.invoked).withFailMessage {
                    "Previous interceptor $prev was not invoked before $this"
                }.isTrue()
            }

            chain.proceed(chain.httpCall)
        }

        override fun toString(): String = name
    }

    private class TestApplicationInterceptor(
        override var name: String = TestApplicationInterceptor::class.simpleName!!,
        override var invoked: Boolean = false,
        override var previousInterceptor: TestInterceptor? = null,
    ) : ApplicationInterceptor, TestInterceptor {
        override fun intercept(chain: Chain): Any {
            invoked = true

            val prev = previousInterceptor
            if (prev != null) {
                assertThat(prev.invoked).withFailMessage {
                    "Previous interceptor $prev was not invoked before $this"
                }.isTrue()
            }

            return chain.proceed(chain.args)
        }

        override fun toString(): String = name
    }

    internal data class Response(val message: String)

    @Singleton
    @TagProductArea(ProductArea.TEST)
    @OpenForTesting
    internal class TestAction @Inject constructor() : WebAction, ParentAction {
        @Get(NO_THROW)
        @ResponseContentType(JaxRsMediaType.APPLICATION_JSON)
        @Suppress("EndpointShouldReturnMessage")
        fun noThrow(): Response = Response("noThrow")

        override fun overridden(): Response = Response("overridden")
    }

    internal interface ParentAction {
        @Get(OVERRIDDEN)
        @ResponseContentType(JaxRsMediaType.APPLICATION_JSON)
        @Suppress("EndpointShouldReturnMessage")
        fun overridden(): Response
    }
}

private const val NO_THROW = "/no-throw"
private const val OVERRIDDEN = "/overridden"
