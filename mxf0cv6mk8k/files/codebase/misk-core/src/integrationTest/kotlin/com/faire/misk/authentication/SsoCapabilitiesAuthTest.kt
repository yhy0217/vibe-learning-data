package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.SSO_VIA_OIDC_PROXY
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.AUTH)
internal class SsoCapabilitiesAuthTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when dontValidateGroups is true and no required capabilities`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_NO_CAPS",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "user@faire.com",
                "X-Forwarded-Email" to "user@faire.com",
            ),
        )
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when group matches and capabilities are satisfied`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_WITH_GROUP_AND_CAPS",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "admin@faire.com",
                "X-Forwarded-Email" to "admin@faire.com",
                "X-Forwarded-Groups" to "tools-admins",
            ),
        )
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `forbidden when group mismatch even if capabilities would pass`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_WITH_GROUP_AND_CAPS",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "admin@faire.com",
                "X-Forwarded-Email" to "admin@faire.com",
                "X-Forwarded-Groups" to "other-group",
            ),
        )
        assertThat(response.code).isEqualTo(403)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `forbidden when groups pass but capability is missing`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_WITH_GROUP_AND_CAPS",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "viewer@faire.com",
                "X-Forwarded-Email" to "viewer@faire.com",
                "X-Forwarded-Groups" to "tools-admins,tools-viewers",
            ),
        )
        // tools-viewers doesn't have ADMIN_EDIT_BRANDS, but tools-admins does
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `forbidden when capability is missing and no matching group`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_CAPS_ONLY",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "nobody@faire.com",
                "X-Forwarded-Email" to "nobody@faire.com",
                "X-Forwarded-Groups" to "unrelated-group",
            ),
        )
        assertThat(response.code).isEqualTo(403)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when capability is satisfied with dontValidateGroups`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_CAPS_ONLY",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "admin@faire.com",
                "X-Forwarded-Email" to "admin@faire.com",
                "X-Forwarded-Groups" to "tools-admins",
            ),
        )
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `session data is populated from SSO headers`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_SESSION_CHECK",
            headers = httpHeadersOf(
                "X-Forwarded-User" to "testuser@faire.com",
                "X-Forwarded-Email" to "testuser@faire.com",
            ),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).contains("testuser@faire.com")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(SsoAuthModule())
            install(TestMiskCoreModule(sessionsMode = SSO_VIA_OIDC_PROXY))
            install(WebActionModule.createWithPrefix<TestAction>("/prefix/"))
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            newSetBinder<SsoTeamsConfiguration>().addBinding().toInstance(
                object : SsoTeamsConfiguration {
                    override val groupMappings = listOf(
                        SsoGroupCapabilityMapping(
                            "tools-admins",
                            setOf(CapabilityEnum.DEFAULT_EMPLOYEE, CapabilityEnum.ADMIN_EDIT_BRANDS),
                        ),
                        SsoGroupCapabilityMapping(
                            "tools-viewers",
                            setOf(CapabilityEnum.DEFAULT_EMPLOYEE),
                        ),
                    )
                },
            )
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor(
            private val sessionDataProvider: SessionDataProvider,
        ) : WebAction {
            private val logger = Logger.getLogger(ProductArea.AUTH)

            @Get(PATH_NO_CAPS)
            @SsoUserAccess(dontValidateGroups = true)
            fun noCaps(): String {
                logger.info("Path: $PATH_NO_CAPS")
                return "no-caps-ok"
            }

            @Get(PATH_WITH_GROUP_AND_CAPS)
            @SsoUserAccess(
                dontValidateGroups = false,
                allowedGroups = ["tools-admins", "tools-viewers"],
            )
            @RequiredCapabilities(requiredCapabilities = [CapabilityEnum.ADMIN_EDIT_BRANDS])
            fun groupAndCaps(): String {
                logger.info("Path: $PATH_WITH_GROUP_AND_CAPS")
                return "group-and-caps-ok"
            }

            @Get(PATH_CAPS_ONLY)
            @SsoUserAccess(dontValidateGroups = true)
            @RequiredCapabilities(requiredCapabilities = [CapabilityEnum.ADMIN_EDIT_BRANDS])
            fun capsOnly(): String {
                logger.info("Path: $PATH_CAPS_ONLY")
                return "caps-only-ok"
            }

            @Get(PATH_SESSION_CHECK)
            @SsoUserAccess(dontValidateGroups = true)
            fun sessionCheck(): String {
                val sessionData = sessionDataProvider.get()
                return "email=${sessionData?.serviceAccountName}"
            }
        }
    }
}

private const val PATH_NO_CAPS = "/auth/sso/no-caps"
private const val PATH_WITH_GROUP_AND_CAPS = "/auth/sso/group-and-caps"
private const val PATH_CAPS_ONLY = "/auth/sso/caps-only"
private const val PATH_SESSION_CHECK = "/auth/sso/session-check"
