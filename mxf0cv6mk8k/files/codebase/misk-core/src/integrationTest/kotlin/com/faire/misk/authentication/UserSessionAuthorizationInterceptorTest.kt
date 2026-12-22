package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.AuthzUtility.AuthzPerformedBy.Capabilities
import com.faire.core.session.AuthzUtility.AuthzPerformedBy.PublicAccess
import com.faire.core.session.AuthzUtility.AuthzPerformedBy.UserRoles
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.UserType
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.authentication.UserSessionAuthorizationInterceptor.Companion.AccessCheckType
import com.faire.misk.authentication.metrics.AuthUserSessionAccessDeniedMetric
import com.faire.misk.authentication.metrics.AuthUserSessionAccessGrantedMetric
import com.faire.misk.authentication.metrics.AuthUserSessionAccessLabelScope.Labels
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.data.UserRole
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Module
import com.google.inject.util.Modules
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
@TagProductArea(ProductArea.WEBSERVER)
internal class UserSessionAuthorizationInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session can access old-style any-access endpoint without required role and capabilities`() {
        sessionDataProvider.setLoggedOutUser()
        assertThat(endpointInvoker.invoke("/prefix$ALL_ROLE_PATH").code).isEqualTo(200)

        assertDetailsLogged(
            path = ALL_ROLE_PATH,
            allowed = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.ALL.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session can access public endpoint`() {
        sessionDataProvider.setLoggedOutUser()
        val path = "/prefix$PUBLIC_ACCESS_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.PUBLIC_ACCESS, path)
        assertDetailsLogged(
            path = PUBLIC_ACCESS_PATH,
            allowed = true,
            allowPublic = true,
            performedBy = setOf(PublicAccess.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session is unauthorized for any-role endpoint`() {
        sessionDataProvider.setLoggedOutUser()
        assertThat(endpointInvoker.invoke("/prefix$ANY_ROLE_PATH").code).isEqualTo(401)
        assertDetailsLogged(
            path = ANY_ROLE_PATH,
            allowed = false,
            allowAnyRole = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session is unauthorized when endpoint requires capabilities`() {
        sessionDataProvider.setLoggedOutUser()
        assertThat(endpointInvoker.invoke("/prefix$RETAILER_PLACE_ORDER_PATH").code).isEqualTo(401)
        assertDetailsLogged(
            path = ADMIN_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = true,
            checkRoles = setOf(UserRole.RETAILER.name),
            missingRoles = setOf(UserRole.RETAILER.name),
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session is unauthorized when endpoint requires admin role`() {
        sessionDataProvider.setLoggedOutUser()

        val path = "/prefix$ADMIN_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(401)

        checkMetricAccessDenied(AccessCheckType.USER_ROLE, path)

        assertDetailsLogged(
            path = ADMIN_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.ADMIN.name),
            missingRoles = setOf(UserRole.ADMIN.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `anonymous user session is unauthorized when endpoint requires retailer role`() {
        sessionDataProvider.setLoggedOutUser()

        assertThat(endpointInvoker.invoke("/prefix$RETAILER_PATH").code).isEqualTo(401)
        assertDetailsLogged(
            path = RETAILER_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.RETAILER.name),
            missingRoles = setOf(UserRole.RETAILER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `regular user session is unauthorized when endpoint requires admin role`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$ADMIN_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(401)

        checkMetricAccessDenied(AccessCheckType.USER_ROLE, path)

        assertDetailsLogged(
            path = ADMIN_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.ADMIN.name),
            missingRoles = setOf(UserRole.ADMIN.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `retailer user session can access public endpoint`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$PUBLIC_ACCESS_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.PUBLIC_ACCESS, path)
        assertDetailsLogged(
            path = PUBLIC_ACCESS_PATH,
            allowed = true,
            allowPublic = true,
            performedBy = setOf(PublicAccess.name),
            checkRoles = setOf(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `retailer user session can access any-role endpoint`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$ANY_ROLE_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path)
        assertDetailsLogged(
            path = ANY_ROLE_PATH,
            allowed = true,
            allowAnyRole = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `retailer user session can access all-roles endpoint`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$ALL_ROLE_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path)
        assertDetailsLogged(
            path = ALL_ROLE_PATH,
            allowed = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.ALL.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `retailer user session can access retailer-only endpoint`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$RETAILER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path)
        assertDetailsLogged(
            path = RETAILER_PATH,
            allowed = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.RETAILER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `regular user session is forbidden when required capability is missing`() {
        sessionDataProvider.setRetailerUser()

        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(403)

        checkMetricAccessDenied(AccessCheckType.CAPABILITIES, path)
        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = false,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = true,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
            missingCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `regular user session can access endpoint with required capability`() {
        val retailerSession = sessionDataProvider.setRetailerUser()
        capabilitiesClient.setUserCapabilities(retailerSession.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.CAPABILITIES, path)
        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = true,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = false,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `brand user session can not access endpoint without required capability`() {
        sessionDataProvider.setBrandUser()
        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        assertThat(endpointInvoker.invoke(path).code).isEqualTo(403)
        checkMetricAccessDenied(AccessCheckType.CAPABILITIES, path)

        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = false,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = true,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
            missingCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `brand user session can not access retailer-only endpoint`() {
        sessionDataProvider.setBrandUser()
        val path = "/prefix$RETAILER_PATH"
        assertThat(endpointInvoker.invoke(path).code).isEqualTo(401)
        checkMetricAccessDenied(AccessCheckType.USER_ROLE, path)

        assertDetailsLogged(
            path = RETAILER_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.RETAILER.name),
            missingRoles = setOf(UserRole.RETAILER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin user can access admin-only endpoint`() {
        sessionDataProvider.setAdminUser()

        val path = "/prefix$ADMIN_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path, UserType.EMPLOYEE)
        assertDetailsLogged(
            path = ADMIN_PATH,
            allowed = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.ADMIN.name),
            missingRoles = setOf(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin impersonating a non-admin user can access admin-only endpoint via impersonation bypass`() {
        // This is a non admin session since we're impersonating a non admin user.
        sessionDataProvider.setRetailerUser(isEmployeeImpersonating = true)

        val response = endpointInvoker.invoke("/prefix$ADMIN_IMPERSONATION_PATH")
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `delegated service account acting as non-admin user cannot access admin-only endpoint via impersonation bypass`() {
        sessionDataProvider.setServiceAccountUser(serviceAccountName = "AI_TOOLS")

        val response = endpointInvoker.invoke("/prefix$ADMIN_IMPERSONATION_PATH")
        assertThat(response.code).isEqualTo(401)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin user can access any-role endpoint`() {
        sessionDataProvider.setAdminUser()

        val path = "/prefix$ANY_ROLE_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path, UserType.EMPLOYEE)
        assertDetailsLogged(
            path = ANY_ROLE_PATH,
            allowed = true,
            allowAnyRole = true,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin user cannot access retailer-only endpoint`() {
        sessionDataProvider.setAdminUser()

        val path = "/prefix$RETAILER_PATH"
        assertThat(endpointInvoker.invoke(path).code).isEqualTo(401)
        checkMetricAccessDenied(AccessCheckType.USER_ROLE, path, userType = UserType.EMPLOYEE)

        assertDetailsLogged(
            path = RETAILER_PATH,
            allowed = false,
            performedBy = setOf(UserRoles.name),
            wouldDenyCapabilities = false,
            checkRoles = setOf(UserRole.RETAILER.name),
            missingRoles = setOf(UserRole.RETAILER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin user can not access endpoint requiring specific capability`() {
        sessionDataProvider.setAdminUser()

        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(403)

        checkMetricAccessDenied(AccessCheckType.CAPABILITIES, path, userType = UserType.EMPLOYEE)
        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = false,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = true,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
            missingCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `admin user can access endpoint requiring specific capability if it has`() {
        val adminSession = sessionDataProvider.setAdminUser()
        capabilitiesClient.setUserCapabilities(adminSession.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.CAPABILITIES, path, userType = UserType.EMPLOYEE)
        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = true,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = false,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `user can access endpoint requiring specific capability without role`() {
        val rolelessSession = sessionDataProvider.setRolelessUser()
        capabilitiesClient.setUserCapabilities(rolelessSession.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        val path = "/prefix$RETAILER_PLACE_ORDER_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.CAPABILITIES, path, userType = UserType.NON_EMPLOYEE)
        assertDetailsLogged(
            path = RETAILER_PLACE_ORDER_PATH,
            allowed = true,
            performedBy = setOf(Capabilities.name),
            wouldDenyCapabilities = false,
            checkCapabilities = setOf(CapabilityEnum.RETAILER_PLACE_ORDER.name),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `default metric logging product area is AUTH`() {
        val adminSession = sessionDataProvider.setAdminUser()
        capabilitiesClient.setUserCapabilities(adminSession.userToken!!, setOf(CapabilityEnum.RETAILER_PLACE_ORDER))

        val path = "/prefix2$ANY_SESSION_NO_PRODUCT_AREA_PATH"
        val response = endpointInvoker.invoke(path)
        assertThat(response.code).isEqualTo(200)

        checkMetricAccessGranted(AccessCheckType.USER_ROLE, path, UserType.EMPLOYEE, productArea = ProductArea.AUTH)
    }

    private fun checkMetricAccessDenied(
        authorizedWith: AccessCheckType,
        path: String,
        userType: UserType = UserType.NON_EMPLOYEE,
    ) {
        assertThatMetric(AuthUserSessionAccessDeniedMetric)
            .withLabels(
                Labels.API withValue path,
                Labels.AUTHORIZED_WITH withValue authorizedWith,
                Labels.USER_TYPE withValue userType,
            )
            .withLabelsFrom(ProductArea.TEST)
            .recordedAtLeastOneMetric()
    }

    private fun checkMetricAccessGranted(
        authorizedWith: AccessCheckType,
        path: String,
        userType: UserType = UserType.NON_EMPLOYEE,
        productArea: ProductArea = ProductArea.TEST,
    ) {
        assertThatMetric(AuthUserSessionAccessGrantedMetric)
            .withLabels(
                Labels.API withValue path,
                Labels.AUTHORIZED_WITH withValue authorizedWith,
                Labels.USER_TYPE withValue userType,
            )
            .withLabelsFrom(productArea)
            .recordedAtLeastOneMetric()
    }

    private fun assertDetailsLogged(
        path: String,
        allowed: Boolean,
        performedBy: Set<String>,
        allowPublic: Boolean = false,
        allowAnyRole: Boolean = false,
        wouldDenyCapabilities: Boolean? = null,
        checkRoles: Set<String> = setOf(),
        checkCapabilities: Set<String> = setOf(),
        missingRoles: Set<String> = setOf(),
        missingCapabilities: Set<String> = setOf(),
    ) {
        val metadata = if (allowed) {
            TestInfoAppender.takeEntries()
                .single { it.message.contains("Path: $path") }.metadata
        } else {
            TestWarningAppender.takeEntries()
                .single { it.message.contains("User did not meet required group membership") }.metadata
        }
        with(metadata) {
            val performedBySet = this.getOrDefault("session.authz.performed_by", "").toString()
                .split(",").toSet()
            assertThat(performedBySet).isEqualTo(performedBy)
            assertThat(this.getOrDefault("session.authz.allowed", "")).isEqualTo(allowed.toString())
            assertThat(this.get("session.authz.allow_public")).isEqualTo(allowPublic.toString())
            assertThat(this.get("session.authz.allow_any_role")).isEqualTo(allowAnyRole.toString())
            assertThat(this.get("session.authz.would_deny_capabilities")).isEqualTo(wouldDenyCapabilities?.toString())
            val checkRolesSet = this.getOrDefault("session.authz.checks.user_roles", null)
                ?.toString()?.split(",")?.toSet() ?: setOf()
            assertThat(checkRolesSet).isEqualTo(checkRoles)
            val checkCapabilitiesSet = this.getOrDefault("session.authz.checks.capabilities", null)
                ?.toString()?.split(",")?.toSet() ?: setOf()
            assertThat(checkCapabilitiesSet).isEqualTo(checkCapabilities)
            val missingRolesSet = this.getOrDefault("session.authz.missing.user_roles", null)
                ?.toString()?.split(",")?.toSet() ?: setOf()
            assertThat(missingRolesSet).isEqualTo(missingRoles)
            val missingCapabilitiesSet = this.getOrDefault("session.authz.missing.capabilities", null)
                ?.toString()?.split(",")?.toSet() ?: setOf()
            assertThat(missingCapabilitiesSet).isEqualTo(missingCapabilities)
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

            install(WebActionModule.createWithPrefix<TestAction>("/prefix/"))
            install(WebActionModule.createWithPrefix<NoAreaAction>("/prefix2/"))
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            private val logger = Logger.getLogger(ProductArea.AUTH)

            @Get(ALL_ROLE_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            fun allRoles(): String {
                logger.info("Path: $ALL_ROLE_PATH")
                return "foo all"
            }

            @Get(PUBLIC_ACCESS_PATH)
            @UserSession(allowPublic = true)
            fun publicAccess(): String {
                logger.info("Path: $PUBLIC_ACCESS_PATH")
                return "foo public"
            }

            @Get(ANY_ROLE_PATH)
            @UserSession(allowAnyRole = true)
            fun anyRole(): String {
                logger.info("Path: $ANY_ROLE_PATH")
                return "foo any"
            }

            @Get(ADMIN_PATH)
            @Suppress("EndpointsAllowingEmployeeRolesMustHaveCapabilities") // Testing user role only endpoints
            @UserSession(allowedRoles = [UserRole.ADMIN])
            fun adminsOnly(): String {
                logger.info("Path: $ADMIN_PATH")
                return "bar"
            }

            @Get(ADMIN_IMPERSONATION_PATH)
            @UserSession(allowedRoles = [UserRole.ADMIN], allowsWhileImpersonating = true)
            fun adminsOnlyAllowingImpersonation(): String {
                logger.info("Path: $ADMIN_IMPERSONATION_PATH")
                return "bar"
            }

            @Get(RETAILER_PATH)
            @UserSession(allowedRoles = [UserRole.RETAILER])
            fun retailerOnly(): String {
                logger.info("Path: $RETAILER_PATH")
                return "roo"
            }

            @Get(RETAILER_PLACE_ORDER_PATH)
            @UserSession(allowedRoles = [UserRole.RETAILER])
            @RequiredCapabilities(requiredCapabilities = [CapabilityEnum.RETAILER_PLACE_ORDER])
            fun orderPlacer(): String {
                logger.info("Path: $RETAILER_PLACE_ORDER_PATH")
                return "roo"
            }
        }

        @Singleton
        @Suppress("IngressMissingProductArea")
        class NoAreaAction @Inject constructor() : WebAction {
            @Get(ANY_SESSION_NO_PRODUCT_AREA_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            fun anySession(): String {
                return "foo"
            }
        }
    }
}

private const val ALL_ROLE_PATH = "/auth/all-role"
private const val ANY_ROLE_PATH = "/auth/any-role"
private const val PUBLIC_ACCESS_PATH = "/auth/public"
private const val ADMIN_PATH = "/auth/admins-only"
private const val ADMIN_IMPERSONATION_PATH = "/auth/admins-only-allowing-impersonation"
private const val RETAILER_PATH = "/auth/retailer"
private const val RETAILER_PLACE_ORDER_PATH = "/auth/retailer-place-order"
private const val ANY_SESSION_NO_PRODUCT_AREA_PATH = "/no-area/retailer-place-order"
