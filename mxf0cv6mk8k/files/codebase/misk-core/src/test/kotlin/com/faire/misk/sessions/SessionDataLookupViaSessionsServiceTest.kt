package com.faire.misk.sessions

import com.faire.api.ApiException
import com.faire.common.RedactedString
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDurationConstants
import com.faire.core.session.SessionDurationConstants.LOGGED_OUT_SESSION_SECONDS
import com.faire.core.session.SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.time.TestClock
import com.faire.metrics.FakeMetricsClient
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES
import com.faire.session.CreateNewRequest
import com.faire.session.CreateNewResponse
import com.faire.session.SessionsClient
import com.faire.session.UserSessionData
import com.faire.session.WhoisByCookieRequest
import com.faire.session.WhoisByCookieResponse
import com.faire.settings.Settings
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Unit tests for [SessionDataLookupViaSessionsService] — the canonical place to exercise the
 * header vs cookie vs missing routing for the gRPC lookup path. Higher-level fall-back and
 * routing tests for JWT decoding live in [SessionDataLookupViaJwtServiceTest].
 *
 * Strict mocks (no `relaxed = true`) are used for [SessionsClient] so that any unexpected call
 * fails the test — this is how the "no RPC call" cases are exercised.
 */
@TagProductArea(ProductArea.SESSIONS)
internal class SessionDataLookupViaSessionsServiceTest {

    private val sessionsClient = mockk<SessionsClient>()
    private val metricsClient = FakeMetricsClient()
    private val settings = mockk<Settings>(relaxed = true)
    private val clock = TestClock()

    private val service = SessionDataLookupViaSessionsService(sessionsClient, metricsClient, settings, clock)

    @BeforeEach
    fun setUp() {
        metricsClient.resetMetrics()
        every { settings.get(RECORD_SESSION_JWT_KID_METRIC_260428) } returns false
        every { settings.get(USER_SESSION_DURATIONS) } returns mapOf(
            SessionDurationConstants.SessionDurationConfigKey.DEFAULT to LOGGED_OUT_SESSION_SECONDS,
        )
    }

    @Test
    fun `header cookie or JWT triggers whoisByCookie and returns wrapped SessionData`() {
        val cookiePayload = makeCookieLikeToken("header-cookie")
        stubWhois(
            cookiePayload = cookiePayload,
            response = WhoisByCookieResponse(
                data_ = UserSessionData(session_token = "stoken", user_token = "u_abc"),
                cookie_payload = "auth-token-1",
            ),
        )

        val result = service.getExistingSessionData(
            sessionAccessTokenList = cookiePayload,
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.sessionData.userTokenString).isEqualTo("u_abc")
        assertThat(result.authenticationToken).isEqualTo(RedactedString("auth-token-1"))
        assertSessionLookupMetricLogged(
            metricsClient,
            SESSION_LOOKUP_TYPES.SESSION_COOKIE_OR_JWT,
            SESSION_LOOKUP_STATUS.SUCCESS,
        )
    }

    @Test
    fun `cookie path triggers whoisByCookie and returns wrapped SessionData`() {
        val cookiePayload = makeCookieLikeToken("cookie-only")
        stubWhois(
            cookiePayload = cookiePayload,
            response = WhoisByCookieResponse(
                data_ = UserSessionData(session_token = "stoken", user_token = "u_xyz"),
                cookie_payload = "auth-token-2",
            ),
        )

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = cookiePayload,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.sessionData.userTokenString).isEqualTo("u_xyz")
        assertThat(result.authenticationToken).isEqualTo(RedactedString("auth-token-2"))
        assertSessionLookupMetricLogged(
            metricsClient,
            SESSION_LOOKUP_TYPES.SESSION_COOKIE_OR_JWT,
            SESSION_LOOKUP_STATUS.SUCCESS,
        )
    }

    @Test
    fun `no credentials returns null and logs MISSING without calling sessions`() {
        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.UNKNOWN, SESSION_LOOKUP_STATUS.MISSING)
    }

    @Test
    fun `non-cookie or non-JWT header token returns null and logs UNKNOWN ERROR without calling sessions`() {
        val result = service.getExistingSessionData(
            sessionAccessTokenList = "raw-session-token",
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.UNKNOWN, SESSION_LOOKUP_STATUS.ERROR)
    }

    @Test
    fun `header that is empty after extractLastToken returns null without calling sessions`() {
        val result = service.getExistingSessionData(
            sessionAccessTokenList = " , ",
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `gRPC INVALID_ARGUMENT is swallowed and logs SESSION_COOKIE_OR_JWT ERROR`() {
        val cookiePayload = makeCookieLikeToken("invalid-cookie")
        stubWhoisToThrow(
            cookiePayload = cookiePayload,
            throwable = GrpcException(GrpcStatus.INVALID_ARGUMENT, "bad cookie"),
        )

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = cookiePayload,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(
            metricsClient,
            SESSION_LOOKUP_TYPES.SESSION_COOKIE_OR_JWT,
            SESSION_LOOKUP_STATUS.ERROR,
        )
    }

    @Test
    fun `null data on response returns null and logs SESSION_COOKIE_OR_JWT ERROR`() {
        val cookiePayload = makeCookieLikeToken("session-missing")
        stubWhois(
            cookiePayload = cookiePayload,
            response = WhoisByCookieResponse(data_ = null, cookie_payload = null),
        )

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = cookiePayload,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(
            metricsClient,
            SESSION_LOOKUP_TYPES.SESSION_COOKIE_OR_JWT,
            SESSION_LOOKUP_STATUS.ERROR,
        )
    }

    @Test
    fun `non-INVALID_ARGUMENT gRPC errors are rethrown as ApiException`() {
        val cookiePayload = makeCookieLikeToken("session-unavailable")
        stubWhoisToThrow(
            cookiePayload = cookiePayload,
            throwable = GrpcException(GrpcStatus.UNAVAILABLE, "sessions down"),
        )

        assertThatThrownBy {
            service.getExistingSessionData(
                sessionAccessTokenList = null,
                cookieValue = cookiePayload,
                account = null,
                logWhenNoSessionProvided = false,
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `createNewSessionData returns wrapped session data using loggedOutExpiresAt from settings`() {
        val expectedExpiresAt = expectedLoggedOutExpiresAt(clock)
        val createNewCall = recordingGrpcCall<CreateNewRequest, CreateNewResponse>(path = "Sessions/CreateNew") { req ->
            CreateNewResponse(
                data_ = UserSessionData(
                    session_token = "new-session",
                    expires_at = req.data_?.expires_at,
                ),
                cookie_payload = "new-cookie",
            )
        }
        every { sessionsClient.CreateNew() } returns createNewCall

        val result = service.createNewSessionData()

        assertThat(result.authenticationToken).isEqualTo(RedactedString("new-cookie"))
        assertThat(result.sessionData.expiresAt!!.millis).isEqualTo(expectedExpiresAt)
    }

    private fun stubWhois(cookiePayload: String, response: WhoisByCookieResponse) {
        val call = recordingGrpcCall<WhoisByCookieRequest, WhoisByCookieResponse>(
            path = "Sessions/WhoisByCookie",
        ) { request ->
            assertThat(request.cookie_payload).isEqualTo(cookiePayload)
            response
        }
        every { sessionsClient.WhoisByCookie() } returns call
    }

    private fun stubWhoisToThrow(cookiePayload: String, throwable: Throwable) {
        val call = recordingGrpcCall<WhoisByCookieRequest, WhoisByCookieResponse>(
            path = "Sessions/WhoisByCookie",
        ) { request ->
            assertThat(request.cookie_payload).isEqualTo(cookiePayload)
            throw throwable
        }
        every { sessionsClient.WhoisByCookie() } returns call
    }
}
