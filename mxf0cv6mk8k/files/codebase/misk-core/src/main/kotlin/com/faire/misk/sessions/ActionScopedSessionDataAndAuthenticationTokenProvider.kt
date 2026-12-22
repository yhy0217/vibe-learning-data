package com.faire.misk.sessions

import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LogMetadataKeys.DEBUG_SESSION_HEADER_VALUE
import com.faire.core.session.AccessTokenHeaders.CI_ACCESS_TOKEN
import com.faire.core.session.AccessTokenHeaders.EXTERNAL_API_ACCESS_TOKEN
import com.faire.core.session.AuthenticationTokenSetterService
import com.faire.core.session.AuthenticationTokenUtils
import com.faire.core.session.AuthzUtility
import com.faire.core.session.CiToolSessionData
import com.faire.core.session.FaireCookieFinder
import com.faire.core.session.NoSession
import com.faire.core.session.RequestInformation
import com.faire.core.session.RobotSessionData
import com.faire.core.session.SessionData.Companion.ROBOT_SESSION_ACCESS_TOKEN
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import com.faire.core.session.SessionSettings
import com.faire.core.session.ShopifyAppProxyRequest
import com.faire.core.session.UserSession
import com.faire.core.tracing.annotate
import com.faire.core.tracing.trace
import com.faire.secret_config_vars.CoreSecretConfigKey
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.settings.Settings
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScopedProvider
import java.util.Optional
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation

/**
 * This version of ActionScopedSessionDataAndAuthenticationTokenProvider is only able to look up existing sessions,
 * and cannot create new ones. Instead it will return an empty Optional.
 */
@Singleton
internal class ReadOnlyActionScopedSessionDataAndAuthenticationTokenProvider @Inject constructor() :
    ActionScopedSessionDataAndAuthenticationTokenProvider(false)

/**
 * This version of ActionScopedSessionDataAndAuthenticationTokenProvider is able to create new sessions, and will
 * do so if it can't look up a session from the request information.
 */
@Singleton
internal class WritableActionScopedSessionDataAndAuthenticationTokenProvider @Inject constructor() :
    ActionScopedSessionDataAndAuthenticationTokenProvider(true)

// We avoid circular dependencies by returning empty while loading session data
private val isLoadingSessionData = ThreadLocal.withInitial { false }

/**
 * Note this is [Optional] in case it is called from an action scope that does not have session data (e.g. in a job).
 * [Optional] also allows us to cache a result that is effectively null instead of having to recompute it for the
 * remainder of the request.
 */
internal abstract class ActionScopedSessionDataAndAuthenticationTokenProvider(
    private val canCreateNewSessions: Boolean,
) : ActionScopedProvider<Optional<SessionDataAndAuthenticationToken>> {
    @Inject
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>

    @Inject
    private lateinit var actionScopedAction: ActionScopedOptional<Action>

    @Inject
    private lateinit var authenticationTokenSetterService: AuthenticationTokenSetterService

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var tracer: Tracer

    @Inject
    private lateinit var sessionDataLookupService: SessionDataLookupService

    @Inject
    private lateinit var secretConfigVars: SecretConfigVars

    @Inject
    private lateinit var authzUtility: AuthzUtility

    override fun get(): Optional<SessionDataAndAuthenticationToken> {
        if (isLoadingSessionData.get()) {
            return Optional.empty()
        }

        try {
            isLoadingSessionData.set(true)
            tracer.trace(operation = "auth") {
                val requestInformation = actionScopedRequestInformation.getIfInScope() ?: return Optional.empty()

                if (actionScopedAction.getIfInScope()?.function?.hasAnnotation<NoSession>() == true) {
                    return Optional.empty()
                }
                if (actionScopedAction.getIfInScope()?.function?.hasAnnotation<ShopifyAppProxyRequest>() == true) {
                    return Optional.empty()
                }

                if (isCiToolRequest(requestInformation)) {
                    return Optional.of(SessionDataAndAuthenticationToken(CiToolSessionData(), null))
                }

                val userSessionAnnotation = actionScopedAction.getIfInScope()?.function?.findAnnotation<UserSession>()
                    ?: return Optional.empty()

                // Grab last reported value in list of cookies
                val cookieValue = FaireCookieFinder.findSessionCookieValue(requestInformation.cookies)

                // Get raw header value for credential evaluation and logging
                var sessionAccessToken = requestInformation.getHeader(WEB_REQUEST_SESSION_HEADER)
                    // Some Data Science users call AI Bridge through Lang Chain, which allows them to specify their auth token
                    // in the OpenAI format. We want to support this to authenticate them as a Faire user and then we specify
                    // the OpenAI API key in the request to OpenAI.
                    ?: requestInformation.getHeader("Authorization")?.removePrefix("Bearer ")

                // Evaluate and log credentials (this normalizes the token for validation)
                authzUtility.evaluateAndLogCredentials(
                    rawWsatHeader = sessionAccessToken,
                    cookieValue = cookieValue,
                )

                // it might be the case that the Authorization header is a non-faire JWT, in which case we want to ignore it
                if (AuthenticationTokenUtils.isNonFaireJwt(sessionAccessToken ?: "")) {
                    sessionAccessToken = null
                }

                // The account string was previously parsed from the 'facnt' query-param as part of the Umbrella brand account
                // switching project. This has since been shelved and is no longer parsed by the backend service. See FD-153628.
                val accountString = null

                if (!env.isProduction && settings.get(SessionSettings.SESSION_HEADER_DEBUG_ENABLED_230601)) {
                    tracer.activeSpan()?.annotate(DEBUG_SESSION_HEADER_VALUE, sessionAccessToken ?: "")
                    tracer.activeSpan()?.annotate(
                        LogMetadataKeys.DEBUG_SESSION_HEADER_IS_AUTH_TOKEN,
                        AuthenticationTokenUtils.authenticationTokenIsCookieOrJwt(
                            authenticationToken = sessionAccessToken ?: "",
                        ),
                    )
                    tracer.activeSpan()?.annotate(
                        LogMetadataKeys.DEBUG_COOKIE_VALUE,
                        cookieValue ?: "",
                    )
                }

                return if (isRobotRequest(requestInformation, userSessionAnnotation)) {
                    Optional.of(SessionDataAndAuthenticationToken(RobotSessionData(), null))
                } else {
                    val requiredUserSession = !userSessionAnnotation.optional
                    var sessionDataAndAuthParam = sessionDataLookupService.getExistingSessionData(
                        sessionAccessToken,
                        cookieValue,
                        accountString,
                        // It's possible that this call is an S2S RPC, which can be made from a job in another service.
                        // In that case, we don't want to log unless we were expecting a user session and we can't create one.
                        logWhenNoSessionProvided = requiredUserSession && !canCreateNewSessions,
                    )
                    if (sessionDataAndAuthParam == null && canCreateNewSessions && requiredUserSession) {
                        sessionDataAndAuthParam = sessionDataLookupService.createNewSessionData()
                    }
                    authenticationTokenSetterService.maybeSetAuthenticationParameter(
                        sessionDataAndAuthParam?.authenticationToken?.unsafelyDecode(),
                    )

                    if (sessionDataAndAuthParam?.sessionData == null) {
                        Optional.empty<SessionDataAndAuthenticationToken>()
                    } else {
                        Optional.ofNullable(sessionDataAndAuthParam)
                    }
                }
            }
        } finally {
            isLoadingSessionData.set(false)
        }
    }

    // Determines if this request should use the CI Tool session.
    private fun isCiToolRequest(
        requestInformation: RequestInformation,
    ): Boolean {
        val ciToolHeaderValue = requestInformation.getHeader(CI_ACCESS_TOKEN)
        if (ciToolHeaderValue.isNullOrBlank()) {
            return false
        }
        return secretConfigVars.getSecretWithFallback(
            CoreSecretConfigKey.CI_AUTH_TOKEN,
            CoreConfigKey.CI_AUTH_TOKEN,
        ).secureCompare(ciToolHeaderValue)
    }
}

// Determines if this request should use a robot session.
// TODO(Sean Benoit): Combine this with the checks in RealUserSessionManager.findOrCreateRaw
fun isRobotRequest(
    requestInformation: RequestInformation,
    userSession: UserSession?,
): Boolean {
    val sessionHeaderValue = requestInformation.getHeader(WEB_REQUEST_SESSION_HEADER)
    val isRobotSessionAccessToken = sessionHeaderValue == ROBOT_SESSION_ACCESS_TOKEN

    val externalApiAccessToken = requestInformation.getHeader(EXTERNAL_API_ACCESS_TOKEN)

    val isRobotUserAgent = requestInformation.userAgent?.isRobot() == true
    val isIndeterminateClient = requestInformation.userAgent == null && externalApiAccessToken == null

    return isRobotSessionAccessToken ||
        isRobotUserAgent ||
        isIndeterminateClient ||
        userSession?.useRobotSession == true
}
