package com.faire.misk.sessions

import com.faire.api.common.toApiException
import com.faire.common.RedactedString
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.AuthenticationTokenUtils
import com.faire.core.session.SessionData
import com.faire.core.session.SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428
import com.faire.core.session.jwt.metrics.IncomingSessionJwtKidPresenceMetricRecorder
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.ERROR
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.MISSING
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS.SUCCESS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES.SESSION_COOKIE_OR_JWT
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES.UNKNOWN
import com.faire.session.SessionsClient
import com.faire.session.WhoisByCookieRequest
import com.faire.session.WhoisByCookieResponse
import com.faire.settings.Settings
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SESSIONS)

/**
 * Makes calls to sessions via GRPC to lookup or create sessions based on the classic cookie,
 * session token (deprecated) or JWT.
 *
 * These GRPC calls will all go back to us-east-1.
 */
@Singleton
internal class SessionDataLookupViaSessionsService @Inject constructor(
    sessionsClient: SessionsClient,
    metricsClient: MetricsClient,
    settings: Settings,
    clock: Clock,
) : SessionDataLookupBaseService(sessionsClient, metricsClient, settings, clock) {

    override fun getExistingSessionData(
        sessionAccessTokenList: String?,
        cookieValue: String?,
        account: String?,
        logWhenNoSessionProvided: Boolean,
        recordKidMetric: Boolean,
    ): SessionDataAndAuthenticationToken? {
        val sessionAccessTokenFromHeader = extractLastToken(sessionAccessTokenList)
        if (recordKidMetric && settings.get(RECORD_SESSION_JWT_KID_METRIC_260428)) {
            IncomingSessionJwtKidPresenceMetricRecorder.recordCredentials(
                xIfWsatCredential = sessionAccessTokenFromHeader,
                cookieCredential = cookieValue,
            )
        }

        val (responseSessionData, responseAuthenticationToken) = when {
            sessionAccessTokenList != null -> {
                val sessionAccessToken = sessionAccessTokenFromHeader ?: return null
                if (AuthenticationTokenUtils.authenticationTokenIsCookieOrJwt(sessionAccessToken)) {
                    val result = whoisByCookie(
                        WhoisByCookieRequest(cookie_payload = sessionAccessToken, account = account),
                    ) ?: return null
                    result.data_ to result.cookie_payload
                } else {
                    logMetric(UNKNOWN, ERROR)
                    return null
                }
            }
            cookieValue != null -> {
                val result = whoisByCookie(
                    WhoisByCookieRequest(cookie_payload = cookieValue, account = account),
                ) ?: return null
                result.data_ to result.cookie_payload
            }
            else -> {
                if (logWhenNoSessionProvided) {
                    logger.info("No session cookie or header provided in request")
                }
                logMetric(UNKNOWN, MISSING)
                return null
            }
        }

        if (responseSessionData == null || responseAuthenticationToken == null) {
            return null
        }

        return SessionDataAndAuthenticationToken(
            SessionData.fromUserSessionData(responseSessionData),
            RedactedString(responseAuthenticationToken),
        )
    }

    private fun whoisByCookie(request: WhoisByCookieRequest): WhoisByCookieResponse? {
        val result = try {
            sessionsClient.WhoisByCookie().executeBlocking(request)
        } catch (ge: GrpcException) {
            // When the provided cookie is invalid, proceed as though no cookie is present
            if (ge.grpcStatus == GrpcStatus.INVALID_ARGUMENT) {
                logger.info("Invalid cookie")
                logMetric(SESSION_COOKIE_OR_JWT, ERROR)
                return null
            }
            throw ge.toApiException()
        }
        if (result.data_ == null) {
            logger.info("No session for provided cookie")
            logMetric(SESSION_COOKIE_OR_JWT, ERROR)
            return null
        }
        logMetric(SESSION_COOKIE_OR_JWT, SUCCESS)
        return result
    }
}
