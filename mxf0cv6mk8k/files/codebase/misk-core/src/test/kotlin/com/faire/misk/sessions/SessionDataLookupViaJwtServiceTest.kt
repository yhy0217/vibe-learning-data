package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.http.InternalServicesUtils.SERVICE_HEADER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.CoreSessionData.CoreSessionDataOrError
import com.faire.core.session.RequestInformation
import com.faire.core.session.RequestInformationBuilder
import com.faire.core.session.SessionDurationConstants.LOGGED_OUT_SESSION_SECONDS
import com.faire.core.session.SessionDurationConstants.SessionDurationConfigKey.DEFAULT
import com.faire.core.session.SessionSettings.BREAK_GLASS_STOP_USING_JWTS_IN_MISK_AUTH_230613
import com.faire.core.session.SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.session.SessionToken
import com.faire.core.session.jwt.JWTValidationFailureType.INVALID_SIGNATURE
import com.faire.core.session.jwt.JWTValidationFailureType.INVALID_TOKEN
import com.faire.core.session.jwt.JWTValidationFailureType.REFRESH_REQUIRED
import com.faire.core.session.jwt.SessionJwtConstants.JWT_VERSION_1
import com.faire.core.session.jwt.SessionJwtParserService
import com.faire.core.time.TestClock
import com.faire.metrics.FakeMetricsClient
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES
import com.faire.persistence.Id
import com.faire.session.JwtRejectionReason
import com.faire.session.JwtRequest
import com.faire.session.JwtResponse
import com.faire.session.SessionsClient
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Unit tests for [SessionDataLookupViaJwtService]. Covers the JWT-only branches: break-glass
 * fall-back, missing credentials, valid JWT, INVALID_TOKEN fall-back, non-INVALID_TOKEN errors,
 * refresh required (success and rejection), header vs cookie precedence, and early refresh.
 *
 * The lookup service it delegates to ([SessionDataLookupViaSessionsService]) is mocked so we
 * test routing decisions only — the gRPC matrix lives in
 * [SessionDataLookupViaSessionsServiceTest].
 *
 * Strict mocks are used for [SessionsClient], the delegate, and the parser so any unexpected
 * collaborator call fails the test.
 */
@TagProductArea(ProductArea.SESSIONS)
internal class SessionDataLookupViaJwtServiceTest {

    private val sessionsClient = mockk<SessionsClient>()
    private val metricsClient = FakeMetricsClient()
    private val settings = mockk<Settings>(relaxed = true)
    private val clock = TestClock()
    private val parser = mockk<SessionJwtParserService>()
    private val sessionDataLookupViaSessionsService = mockk<SessionDataLookupViaSessionsService>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private val service = SessionDataLookupViaJwtService(
        sessionsClient = sessionsClient,
        settings = settings,
        clock = clock,
        sessionJwtParserService = parser,
        sessionDataLookupViaSessionsService = sessionDataLookupViaSessionsService,
        actionScopedRequestInformation = actionScopedRequestInformation,
        metricsClient = metricsClient,
    )

    @BeforeEach
    fun setUp() {
        metricsClient.resetMetrics()
        every { settings.get(BREAK_GLASS_STOP_USING_JWTS_IN_MISK_AUTH_230613) } returns false
        every { settings.get(RECORD_SESSION_JWT_KID_METRIC_260428) } returns false
        every { settings.get(USER_SESSION_DURATIONS) } returns mapOf(DEFAULT to LOGGED_OUT_SESSION_SECONDS)
        every { actionScopedRequestInformation.getIfInScope() } returns null
    }

    @Test
    fun `break glass setting routes the entire call to the sessions service without parsing`() {
        every { settings.get(BREAK_GLASS_STOP_USING_JWTS_IN_MISK_AUTH_230613) } returns true
        val expected = SessionDataAndAuthenticationToken(
            mockk(relaxed = true),
            RedactedString("delegated"),
        )
        every {
            sessionDataLookupViaSessionsService.getExistingSessionData(
                sessionAccessTokenList = "h",
                cookieValue = "c",
                account = null,
                logWhenNoSessionProvided = false,
                recordKidMetric = true,
            )
        } returns expected

        val result = service.getExistingSessionData(
            sessionAccessTokenList = "h",
            cookieValue = "c",
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isSameAs(expected)
    }

    @Test
    fun `no header or cookie returns null and logs UNKNOWN MISSING`() {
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
    fun `valid JWT returns parsed session data without calling delegate`() {
        val coreSessionData = stubCoreSessionData(version = JWT_VERSION_1)
        every { parser.parse("the-jwt", null) } returns CoreSessionDataOrError.Valid(coreSessionData)

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = "the-jwt",
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.sessionData).isSameAs(coreSessionData)
        assertThat(result.authenticationToken).isEqualTo(RedactedString("the-jwt"))
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.SUCCESS)
    }

    @Test
    fun `header takes precedence over cookie when both are set`() {
        val coreSessionData = stubCoreSessionData(version = JWT_VERSION_1)
        every { parser.parse("header-jwt", null) } returns CoreSessionDataOrError.Valid(coreSessionData)

        val result = service.getExistingSessionData(
            sessionAccessTokenList = "header-jwt",
            cookieValue = "cookie-jwt",
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.authenticationToken).isEqualTo(RedactedString("header-jwt"))
    }

    @Test
    fun `INVALID_TOKEN parse error falls back to sessions delegate`() {
        every { parser.parse("classic-cookie", null) } returns CoreSessionDataOrError.Invalid(
            listOf(CoreSessionDataOrError.Error(INVALID_TOKEN, "not a JWT")),
        )
        val expected = SessionDataAndAuthenticationToken(
            mockk(relaxed = true),
            RedactedString("delegated"),
        )
        every {
            sessionDataLookupViaSessionsService.getExistingSessionData(
                sessionAccessTokenList = null,
                cookieValue = "classic-cookie",
                account = null,
                logWhenNoSessionProvided = false,
                recordKidMetric = false,
            )
        } returns expected

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = "classic-cookie",
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isSameAs(expected)
    }

    @Test
    fun `non-INVALID_TOKEN parse error returns null and does not delegate`() {
        every { parser.parse("bad-jwt", null) } returns CoreSessionDataOrError.Invalid(
            listOf(CoreSessionDataOrError.Error(INVALID_SIGNATURE, "bad signature")),
        )

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = "bad-jwt",
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.ERROR)
    }

    @Test
    fun `refresh-required JWT with a refresh rejection returns null`() {
        val coreSessionData = stubCoreSessionData(version = JWT_VERSION_1)
        val staleJwt = "stale-jwt-1234567890"
        every { parser.parse(staleJwt, null) } returns CoreSessionDataOrError.Expired(
            coreSessionData = coreSessionData,
            error = CoreSessionDataOrError.Error(REFRESH_REQUIRED, "expired"),
        )
        var capturedRequest: JwtRequest? = null
        val refreshCall = recordingGrpcCall<JwtRequest, JwtResponse>(path = "Sessions/RefreshOrRejectJwt") { request ->
            capturedRequest = request
            JwtResponse(
                refreshedJwt = null,
                rejectionReason = JwtRejectionReason.LOGGED_OUT,
                rejectionMessage = "user logged out",
            )
        }
        every { sessionsClient.RefreshOrRejectJwt() } returns refreshCall

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = staleJwt,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNull()
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.ERROR)
        assertThat(capturedRequest?.jwtPayload).isEqualTo(staleJwt)
    }

    @Test
    fun `refresh-required JWT with a successful refresh returns refreshed session and token`() {
        val expiredData = stubCoreSessionData(version = JWT_VERSION_1)
        val refreshedData = stubCoreSessionData(version = JWT_VERSION_1)
        val staleJwt = "stale-jwt-1234567890"
        every { parser.parse(staleJwt, null) } returns CoreSessionDataOrError.Expired(
            coreSessionData = expiredData,
            error = CoreSessionDataOrError.Error(REFRESH_REQUIRED, "expired"),
        )
        every { parser.parse("refreshed-jwt", null) } returns CoreSessionDataOrError.Valid(refreshedData)
        var capturedRequest: JwtRequest? = null
        val refreshCall = recordingGrpcCall<JwtRequest, JwtResponse>(path = "Sessions/RefreshOrRejectJwt") { request ->
            capturedRequest = request
            JwtResponse(refreshedJwt = "refreshed-jwt")
        }
        every { sessionsClient.RefreshOrRejectJwt() } returns refreshCall

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = staleJwt,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.sessionData).isSameAs(refreshedData)
        assertThat(result.authenticationToken).isEqualTo(RedactedString("refreshed-jwt"))
        assertSessionLookupMetricLogged(metricsClient, SESSION_LOOKUP_TYPES.JWT, SESSION_LOOKUP_STATUS.SUCCESS)
        assertThat(capturedRequest?.jwtPayload).isEqualTo(staleJwt)
    }

    @Test
    fun `external request with near-expiry JWT triggers early refresh`() {
        val nearExpiryJwt = "near-expiry-jwt-12"
        val refreshedData = stubCoreSessionData(version = JWT_VERSION_1)
        val nearExpiryData = stubCoreSessionData(version = JWT_VERSION_1)
        every { nearExpiryData.isRefreshRequiredWithEpsilon(any()) } returns true
        every { parser.parse(nearExpiryJwt, null) } returns CoreSessionDataOrError.Valid(nearExpiryData)
        every { parser.parse("refreshed-jwt", null) } returns CoreSessionDataOrError.Valid(refreshedData)
        every { actionScopedRequestInformation.getIfInScope() } returns externalRequestInformation()
        var refreshInvoked = false
        val refreshCall = recordingGrpcCall<JwtRequest, JwtResponse>(path = "Sessions/RefreshOrRejectJwt") {
            refreshInvoked = true
            JwtResponse(refreshedJwt = "refreshed-jwt")
        }
        every { sessionsClient.RefreshOrRejectJwt() } returns refreshCall

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = nearExpiryJwt,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(refreshInvoked).isTrue()
        assertThat(result).isNotNull()
        assertThat(result!!.sessionData).isSameAs(refreshedData)
    }

    @Test
    fun `internal request with near-expiry JWT does not trigger early refresh`() {
        val nearExpiryJwt = "near-expiry-jwt-12"
        val nearExpiryData = stubCoreSessionData(version = JWT_VERSION_1)
        every { nearExpiryData.isRefreshRequiredWithEpsilon(any()) } returns true
        every { parser.parse(nearExpiryJwt, null) } returns CoreSessionDataOrError.Valid(nearExpiryData)
        every { actionScopedRequestInformation.getIfInScope() } returns internalRequestInformation()

        val result = service.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = nearExpiryJwt,
            account = null,
            logWhenNoSessionProvided = false,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.sessionData).isSameAs(nearExpiryData)
        assertThat(result.authenticationToken).isEqualTo(RedactedString(nearExpiryJwt))
    }

    private fun stubCoreSessionData(
        version: Long,
        userSessionId: Id<*>? = mockk(),
    ): CoreSessionData {
        val data = mockk<CoreSessionData>(relaxed = true)
        every { data.version } returns version
        @Suppress("DEPRECATION")
        every { data.userSessionId } returns userSessionId
        every { data.userSessionToken } returns SessionToken("session-token")
        return data
    }

    private fun externalRequestInformation(): RequestInformation = requestInformation()

    private fun internalRequestInformation(): RequestInformation = requestInformation(
        SERVICE_HEADER to listOf("backend.default.serviceaccount.identity.linkerd.cluster.local"),
    )

    private fun requestInformation(vararg headers: Pair<String, List<String>>): RequestInformation =
        RequestInformationBuilder.fromRawRequest(
            method = "GET",
            rawRequestUrl = "https://www.faire.com/",
            headers = mapOf(*headers),
        )
}
