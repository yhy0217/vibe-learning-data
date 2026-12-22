package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.http.InternalServicesUtils
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionSettings.BREAK_GLASS_STOP_USING_JWTS_IN_MISK_AUTH_230613
import com.faire.core.session.SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428
import com.faire.core.session.jwt.JWTValidationFailureType
import com.faire.core.session.jwt.JwtLogLevel
import com.faire.core.session.jwt.SessionJwtConstants.appliesToDeprecatedIdClaim
import com.faire.core.session.jwt.SessionJwtParserService
import com.faire.core.session.jwt.metrics.IncomingSessionJwtKidPresenceMetricRecorder
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.ERROR
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.MISSING
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.SUCCESS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES.JWT
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES.UNKNOWN
import com.faire.session.JwtRequest
import com.faire.session.SessionsClient
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SESSIONS)

/**
 * Looks at JWTs to parse out user session information locally and return it without GRPC calls to sessions. Session
 * refreshes will GRPC to the sessions service, but in the local region.
 *
 * If the JWT has a parsing error, it falls back to [SessionDataLookupViaSessionsService] and
 * looks up the token in us-east-1.
 *
 * Creating new sessions still requires GRPC calls to sessions in us-east-1.
 */
@Singleton
internal class SessionDataLookupViaJwtService @Inject constructor(
    sessionsClient: SessionsClient,
    settings: Settings,
    clock: Clock,
    private val sessionJwtParserService: SessionJwtParserService,
    private val sessionDataLookupViaSessionsService: SessionDataLookupViaSessionsService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    metricsClient: MetricsClient,
) : SessionDataLookupBaseService(sessionsClient, metricsClient, settings, clock) {

    override fun getExistingSessionData(
        sessionAccessTokenList: String?,
        cookieValue: String?,
        account: String?,
        logWhenNoSessionProvided: Boolean,
        recordKidMetric: Boolean,
    ): SessionDataAndAuthenticationToken? {
        if (settings.get(BREAK_GLASS_STOP_USING_JWTS_IN_MISK_AUTH_230613)) {
            return sessionDataLookupViaSessionsService.getExistingSessionData(
                sessionAccessTokenList = sessionAccessTokenList,
                cookieValue = cookieValue,
                account = account,
                logWhenNoSessionProvided = logWhenNoSessionProvided,
                recordKidMetric = recordKidMetric,
            )
        }

        val sessionAccessTokenFromHeader = extractLastToken(sessionAccessTokenList)
        val sessionAccessToken = sessionAccessTokenFromHeader ?: cookieValue
        if (sessionAccessToken.isNullOrBlank()) {
            if (logWhenNoSessionProvided) {
                logger.info("No session cookie or header provided in request")
            }
            logMetric(UNKNOWN, MISSING)
            return null
        }

        if (recordKidMetric && settings.get(RECORD_SESSION_JWT_KID_METRIC_260428)) {
            IncomingSessionJwtKidPresenceMetricRecorder.recordCredentials(
                xIfWsatCredential = sessionAccessTokenFromHeader,
                cookieCredential = cookieValue,
            )
        }

        val jwtOrError = sessionJwtParserService.parse(sessionAccessToken, account)

        when {
            jwtOrError.isRefreshRequired() || shouldEarlyRefresh(jwtOrError.coreSessionData) -> {
                return refreshSession(sessionAccessToken, account)
            }
            jwtOrError.valid() -> {
                val sessionData = jwtOrError.coreSessionData!!
                if (sessionData.version.appliesToDeprecatedIdClaim() && sessionData.userSessionId == null) {
                    return sessionDataLookupViaSessionsService.getExistingSessionData(
                        sessionAccessTokenList = sessionAccessTokenList,
                        cookieValue = cookieValue,
                        account = account,
                        logWhenNoSessionProvided = logWhenNoSessionProvided,
                        recordKidMetric = false,
                    )
                }
                logMetric(JWT, SUCCESS)
                return SessionDataAndAuthenticationToken(
                    sessionData,
                    RedactedString(sessionAccessToken),
                )
            }
            // Here we've likely gotten a classic cookie or some other value, and can fall back to sessions lookup.
            jwtOrError.hasErrorOfType(JWTValidationFailureType.INVALID_TOKEN) -> {
                return sessionDataLookupViaSessionsService.getExistingSessionData(
                    sessionAccessTokenList = sessionAccessTokenList,
                    cookieValue = cookieValue,
                    account = account,
                    logWhenNoSessionProvided = logWhenNoSessionProvided,
                    recordKidMetric = false,
                )
            }
            // Here the JWT itself has some error, and we can reject this out of hand
            else -> {
                logMetric(JWT, ERROR)
                val firstError = jwtOrError.errors?.first()!!
                val message = "JWT errors: ${jwtOrError.errors?.map { it.type }}"
                when (firstError.type.logLevel) {
                    JwtLogLevel.ERROR -> {
                        val cause = firstError.cause
                        if (cause != null) {
                            logger.error(cause, message)
                        } else {
                            logger.error(message)
                        }
                    }
                    JwtLogLevel.WARN -> logger.warn(message)
                    JwtLogLevel.INFO -> logger.info(message)
                }
                return null
            }
        }
    }

    private fun shouldEarlyRefresh(sessionData: CoreSessionData?): Boolean {
        if (sessionData == null) {
            return false
        }
        val requestInformation = actionScopedRequestInformation.getIfInScope() ?: return false
        if (!InternalServicesUtils.isExternal(requestInformation)) {
            return false
        }
        return sessionData.isRefreshRequiredWithEpsilon(clock.currentDateTime())
    }

    private fun refreshSession(
        sessionAccessToken: String,
        account: String?,
    ): SessionDataAndAuthenticationToken? {
        val response = sessionsClient.RefreshOrRejectJwt()
            .executeBlocking(JwtRequest(sessionAccessToken))

        if (response.rejectionReason != null) {
            logger.error(
                "Refresh errors for '${sessionAccessToken.substring(0, 12)}' :" +
                    " ${response.rejectionReason}: ${response.rejectionMessage}",
            )
            logMetric(JWT, ERROR)
            return null
        } else {
            val updatedSessionData = sessionJwtParserService.parse(response.refreshedJwt!!, account).validOrThrow()
            logMetric(JWT, SUCCESS)
            return SessionDataAndAuthenticationToken(
                updatedSessionData,
                RedactedString(response.refreshedJwt!!),
            )
        }
    }
}
