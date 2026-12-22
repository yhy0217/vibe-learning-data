package com.faire.misk.sessions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.AuthenticationTokenProvider
import com.faire.core.session.NoSession
import com.faire.core.session.SessionData
import com.faire.core.session.UserSession
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.TEST)
internal class ActionScopedSessionDataProviderTestAction @Inject constructor(
    private val actionScopedSessionData: ActionScopedOptional<SessionData>,
    private val actionScopedAuthenticationToken: AuthenticationTokenProvider,
) : WebAction {
    @Get(CHECK_ROBOT_SESSION_PATH)
    @UserSession(allowedRoles = [UserRole.ALL], useRobotSession = true)
    fun checkRobotSession(): String {
        return actionScopedSessionData.getOrThrow().isRobot.toString()
    }

    @Get(CHECK_CI_TOOL_SESSION_PATH)
    @UserSession(allowedRoles = [UserRole.ALL], useRobotSession = true)
    fun checkCiToolSession(): String {
        return actionScopedSessionData.getOrThrow().userRoles.contains(UserRole.CI_TOOL).toString()
    }

    @Get(MISSING_USER_SESSION_PATH)
    @AnyServiceAccess
    fun noUserSessionAnnotation(): String {
        return actionScopedSessionData.getIfInScope().toString()
    }

    @Get(OPTIONAL_USER_SESSION_GET_USER_TOKEN_PATH)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    fun optionalUserSessionReturnUserToken(): String {
        return actionScopedSessionData.getIfInScope()?.userToken?.id ?: "No user token"
    }

    @Get(OPTIONAL_USER_SESSION_GET_AUTH_TOKEN_PATH)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    fun optionalUserSessionReturnAuthToken(): String {
        return actionScopedAuthenticationToken.get()?.unsafelyDecode() ?: "No auth token"
    }

    @Get(OPTIONAL_USER_SESSION_WITH_ALLOW_ROLES_GET_USER_TOKEN_PATH)
    @UserSession(optional = true, allowedRoles = [UserRole.RETAILER])
    fun optionalUserSessionReturnAuthTokenWithAllowedRoles(): String {
        return actionScopedSessionData.getIfInScope()?.userToken?.id ?: "No user token"
    }

    @Get(OPTIONAL_USER_SESSION_WITH_REQUIRED_CAPABILITIES_GET_USER_TOKEN_PATH)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @RequiredCapabilities(requiredCapabilities = [CapabilityEnum.DB_EXPLORER])
    fun optionalUserSessionReturnAuthTokenWithRequiredCapabilities(): String {
        return actionScopedSessionData.getIfInScope()?.userToken?.id ?: "No user token"
    }

    @Get(RETURN_USER_TOKEN_PATH)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun returnUserToken(): String {
        return actionScopedSessionData.getOrThrow().userToken?.id ?: "No user token"
    }

    @Get(RETURN_AUTH_TOKEN_PATH)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun returnAuthToken(): String {
        return actionScopedAuthenticationToken.get()?.unsafelyDecode() ?: "No auth token"
    }

    @Get(NO_USER_SESSION_PATH)
    @NoSession
    fun noUserSession(): String {
        return actionScopedSessionData.getIfInScope()?.toString() ?: "No session"
    }

    companion object {
        const val CHECK_ROBOT_SESSION_PATH = "/check-robot-session"
        const val CHECK_CI_TOOL_SESSION_PATH = "/check-ci-tool-session"
        const val MISSING_USER_SESSION_PATH = "/missing-user-session"
        const val OPTIONAL_USER_SESSION_GET_USER_TOKEN_PATH = "/optional-get-user-token"
        const val OPTIONAL_USER_SESSION_GET_AUTH_TOKEN_PATH = "/optional-get-auth-token"
        const val OPTIONAL_USER_SESSION_WITH_ALLOW_ROLES_GET_USER_TOKEN_PATH = "/optional-get-user-token-with-allow-roles"
        const val OPTIONAL_USER_SESSION_WITH_REQUIRED_CAPABILITIES_GET_USER_TOKEN_PATH = "/optional-get-user-token-with-rc"
        const val RETURN_USER_TOKEN_PATH = "/return-user-token"
        const val RETURN_AUTH_TOKEN_PATH = "/return-auth-token"
        const val NO_USER_SESSION_PATH = "/no-user-session"
    }
}
