package com.faire.misk.logging

import com.faire.api.isInstanceOf
import com.faire.brand.valuesegments.AbsentBrandHvhpFlagProvider
import com.faire.brand.valuesegments.BrandHvhpFlagProvider
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogMetadataKeys.SESSION_RETAILER_TOKEN
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.proto.data.UserRole
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.writemode.WriteMode
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.AssertionsForInterfaceTypes.assertThat
import org.junit.jupiter.api.Test

private const val WITHOUT_ANNOTATION = "/api/without"
private const val WITH_ANNOTATION = "/api/with"
private const val SESSION_DATA_KEY_PREFIX = "session."

@MiskTest(startService = true)
@TagProductArea(ProductArea.SESSIONS)
internal class UserSessionsLoggingContextInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var brandHvhpFlagProvider: BrandHvhpFlagProvider

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `calling endpoints without the annotation results in no session metadata in MDC`() {
        val response = endpointInvoker.invoke(path = WITHOUT_ANNOTATION)
        assertThat(response.code).isEqualTo(200)
        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == WITHOUT_ANNOTATION }!!
        assertThat(logEntry.metadata.keys)
            .describedAs("no log metadata for session data exists, with keys starting $SESSION_DATA_KEY_PREFIX")
            .noneMatch { it.startsWith(SESSION_DATA_KEY_PREFIX) }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `calling endpoints with the annotation results in session metadata in MDC`() {
        val retailerSessionData = sessionDataProvider.setRetailerUser()
        val response = endpointInvoker.invoke(path = WITH_ANNOTATION)
        assertThat(response.code).isEqualTo(200)
        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == WITH_ANNOTATION }!!
        assertThat(logEntry.metadata.keys)
            .describedAs("some log metadata for session data exists, with keys starting $SESSION_DATA_KEY_PREFIX")
            .anyMatch { it.startsWith(SESSION_DATA_KEY_PREFIX) }
        assertThat(logEntry.metadata[LogMetadataKeys.SESSION_WRITE_MODE]).isEqualTo(WriteMode.WRITE_MODE_RW.name)
        assertThat(logEntry.metadata[SESSION_RETAILER_TOKEN])
            .describedAs("the retailer token should be in the log metadata")
            .isEqualTo(retailerSessionData.retailerTokenString)
        assertThat(logEntry.metadata[LogMetadataKeys.SESSION_USER_LOGGED_IN])
            .describedAs("the logged_in status should be in the log metadata")
            .isEqualTo("true")
    }

    @Test
    fun `the no-op HVHP provider survives the module override, so an unbound service reads nothing`() {
        with(brandHvhpFlagProvider) {
            assertThat(this).isInstanceOf<AbsentBrandHvhpFlagProvider>()
            assertThat(hasSource).isFalse()
        }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                object : Module by Modules.override(TestMiskCoreModule())
                    .with(
                        object : KAbstractModule() {
                            override fun configure() {
                                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<CapabilitiesClient>().to<FakeCapabilitiesClient>()
                            }
                        },
                    ) {},
            )

            multibind<NetworkInterceptor.Factory>().to<UserSessionsLoggingContextInterceptor.Factory>()
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            private val logger = Logger.getLogger(ProductArea.SESSIONS)

            @Get(WITHOUT_ANNOTATION)
            @Unauthenticated
            fun withoutAnnotation(): String {
                logger.info(WITHOUT_ANNOTATION)
                return "hello"
            }

            @Get(WITH_ANNOTATION)
            @UserSession(allowedRoles = [UserRole.RETAILER])
            fun withAnnotation(): String {
                logger.info(WITH_ANNOTATION)
                return "hello"
            }
        }
    }
}
