package com.faire.misk.sessions

import com.faire.api.ApiException
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.SessionData.Companion.WEB_SESSION_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.fromUserSessionData
import com.faire.core.session.SessionSettings
import com.faire.core.session.SessionSettings.ISSUE_JWT_VERSION
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.session.jwt.JwtTestUtils
import com.faire.core.session.jwt.SessionJwtConstants.VERSION_PARAMETER
import com.faire.core.session.jwt.TestSessionPrivateKeySourceProvider
import com.faire.core.session.jwt.TestSessionPublicKeySourceProvider
import com.faire.core.session.jwt.metrics.IncomingSessionJwtKidPresenceMetric
import com.faire.core.session.jwt.metrics.IncomingSessionJwtKidPresenceMetric.Labels
import com.faire.core.session.jwt.metrics.IncomingSessionJwtKidPresenceMetric.Source
import com.faire.core.time.TestClock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskWebActionsModule
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.RETURN_USER_TOKEN_PATH
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_JWT
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_SESSIONS
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.faire.sessions.FakeSessionsS2sClient
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Module
import com.google.inject.util.Modules
import com.nimbusds.jose.JOSEObjectType
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.crypto.opts.AllowWeakRSAKey
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebActionModule
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.security.Security
import kotlin.properties.Delegates

private const val METRIC_TEST_SESSION_JWT_KEY_ID = "defaultTestKey"
private const val RAW_SESSION_TOKEN = "raw-session-token"
private const val DEFAULT_USER_TOKEN = "u_123"
private const val SECOND_USER_TOKEN = "u_456"
private const val DEFAULT_SESSION_TOKEN = "SESSION_TOKEN"
private const val SECOND_SESSION_TOKEN = "SESSION_TOKEN_2"

@TagProductArea(ProductArea.WEBSERVER)
@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
internal class JwtBasedIncomingSessionJwtKidPresenceMetricActionScopedSessionDataProviderTest :
    IncomingSessionJwtKidPresenceMetricActionScopedSessionDataProviderBaseTest(READ_WRITE_VIA_JWT)

@TagProductArea(ProductArea.WEBSERVER)
@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
internal class SessionsBasedIncomingSessionJwtKidPresenceMetricActionScopedSessionDataProviderTest :
    IncomingSessionJwtKidPresenceMetricActionScopedSessionDataProviderBaseTest(READ_WRITE_VIA_SESSIONS)

@TagProductArea(ProductArea.WEBSERVER)
internal abstract class IncomingSessionJwtKidPresenceMetricActionScopedSessionDataProviderBaseTest(
    private val sessionsMode: MiskSessionsModule.SessionsMode,
) {
    @MiskTestModule
    private val module: Module = Modules.override(TestMiskWebActionsModule(sessionsMode)).with(
        object : KAbstractModule() {
            override fun configure() {
                Security.addProvider(BouncyCastleProvider())
                install(WebActionModule.create<ActionScopedSessionDataProviderTestAction>())
                install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
            }
        },
    )

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionsS2sClient: FakeSessionsS2sClient

    @Inject
    private lateinit var jwtTestUtils: JwtTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sessionPrivateKeySourceProvider: TestSessionPrivateKeySourceProvider

    @Inject
    private lateinit var sessionPublicKeySourceProvider: TestSessionPublicKeySourceProvider

    @Inject
    private lateinit var settings: Settings

    private var jwtVersion by Delegates.notNull<Long>()

    private val validRsaKey = RSAKeyGenerator(1024, true)
        .keyID(METRIC_TEST_SESSION_JWT_KEY_ID)
        .algorithm(JWSAlgorithm.PS256)
        .keyUse(KeyUse.SIGNATURE)
        .generate()

    /**
     * No-kid public JWK over the same RSA material, exposed as a separate JWKSet entry so the
     * public set mirrors a key rotation: one legacy entry (no kid) for legacy JWTs, one new entry
     * (with kid) for new JWTs. Required by [com.faire.core.session.jwt.StrictKidJwsKeySelector],
     * which only matches a header without a kid against keys without a kid.
     */
    private val validRsaPublicKeyWithoutKid = RSAKey.Builder(validRsaKey.toRSAPublicKey())
        .algorithm(JWSAlgorithm.PS256)
        .keyUse(KeyUse.SIGNATURE)
        .build()

    @BeforeEach
    fun setup() {
        sessionPublicKeySourceProvider.overridePublicKeySet(
            JWKSet(listOf(validRsaKey.toPublicJWK(), validRsaPublicKeyWithoutKid)),
        )
        sessionPrivateKeySourceProvider.overridePrivateKey(validRsaKey)
        jwtVersion = settings.get(ISSUE_JWT_VERSION)
        settingsMutator.writeSingleValue(
            SessionSettings.USER_SESSION_DURATIONS, // not set by default in test env
            USER_SESSION_DURATIONS.metadata.defaultValue,
        )
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, false)
    }

    @Test
    fun `session JWT kid metric is not recorded when setting is off`() {
        val jwt = upsertUserSessionAndCreateJwt()

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${jwt.serialize()}"),
        )

        assertThat(response.body.string()).isEqualTo(DEFAULT_USER_TOKEN)
        assertThatMetric(IncomingSessionJwtKidPresenceMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `session JWT kid metric records cookie JWT without kid`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)
        val jwt = upsertUserSessionAndCreateJwt()

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${jwt.serialize()}"),
        )

        assertThat(response.body.string()).isEqualTo(DEFAULT_USER_TOKEN)
        assertIncomingSessionJwtKidMetric(
            hasKid = false,
            jwtParseable = true,
            source = Source.COOKIE,
        )
    }

    // Pins the post-rollout end state for the cookie path: once the backend starts issuing kid'd
    // session cookies, the metric must bin them as (has_kid=true, source=COOKIE). Without this
    // pin the rollout dashboard would silently undercount migrated cookie traffic.
    @Test
    fun `session JWT kid metric records cookie JWT with kid`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)
        val jwt = upsertUserSessionAndCreateJwt(hasKid = true)

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${jwt.serialize()}"),
        )

        assertThat(response.body.string()).isEqualTo(DEFAULT_USER_TOKEN)
        assertIncomingSessionJwtKidMetric(
            hasKid = true,
            jwtParseable = true,
            source = Source.COOKIE,
        )
    }

    @Test
    fun `session JWT kid metric records header JWT with kid`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)
        val jwt = upsertUserSessionAndCreateJwt(hasKid = true)

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = jwt.serialize(),
        )

        assertThat(response.body.string()).isEqualTo(DEFAULT_USER_TOKEN)
        assertIncomingSessionJwtKidMetric(
            hasKid = true,
            jwtParseable = true,
            source = Source.X_IF_WSAT,
        )
    }

    // Pins the pre-rollout / legacy-client state for the header path: clients that send a parseable
    // session JWT in X-IF-WSAT but without a kid header should be binned as
    // (has_kid=false, source=X_IF_WSAT, parseable=true), distinct from the raw-token case below.
    @Test
    fun `session JWT kid metric records header JWT without kid`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)
        val jwt = upsertUserSessionAndCreateJwt()

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = jwt.serialize(),
        )

        assertThat(response.body.string()).isEqualTo(DEFAULT_USER_TOKEN)
        assertIncomingSessionJwtKidMetric(
            hasKid = false,
            jwtParseable = true,
            source = Source.X_IF_WSAT,
        )
    }

    @Test
    fun `session JWT kid metric records raw header token as non parseable JWT`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = RAW_SESSION_TOKEN,
        )

        assertThat(response.body.string()).isEqualTo("No user token")
        assertIncomingSessionJwtKidMetric(
            hasKid = false,
            jwtParseable = false,
            source = Source.X_IF_WSAT,
        )
    }

    @Test
    fun `session JWT kid metric records header and cookie sources when both are present`() {
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, true)
        val cookieJwt = upsertUserSessionAndCreateJwt()
        val headerJwt = upsertUserSessionAndCreateJwt(
            userToken = SECOND_USER_TOKEN,
            sessionToken = SECOND_SESSION_TOKEN,
            hasKid = true,
        )

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = headerJwt.serialize(),
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${cookieJwt.serialize()}"),
        )

        assertThat(response.body.string()).isEqualTo(SECOND_USER_TOKEN)
        assertIncomingSessionJwtKidMetric(
            hasKid = true,
            jwtParseable = true,
            source = Source.X_IF_WSAT,
        )
        assertIncomingSessionJwtKidMetric(
            hasKid = false,
            jwtParseable = true,
            source = Source.COOKIE,
        )
    }

    private fun upsertUserSessionAndCreateJwt(
        userToken: String = DEFAULT_USER_TOKEN,
        sessionToken: String = DEFAULT_SESSION_TOKEN,
        hasKid: Boolean = false,
    ): SignedJWT {
        val sessionDataProto = UserSessionData(
            user_token = userToken,
            session_token = sessionToken,
        )
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(sessionDataProto),
            ),
        )
        val sessionData = fromUserSessionData(sessionDataProto)
        val jwtClaimSet = jwtTestUtils.createClaimsSet(
            version = settings.get(ISSUE_JWT_VERSION),
            sessionToken = sessionData.userSessionToken.tokenId,
            userToken = sessionData.userTokenString,
            impersonatorToken = null,
            localeKey = sessionData.userLocaleKey?.toLocaleId(),
            issuingDateInSeconds = clock.currentTimeSeconds(),
            visitStartTimeInMillisOrSeconds = clock.currentTimeSeconds(),
            signupSessionToken = sessionData.signupSessionToken?.id,
            rootTeamIdentifiers = listOf(),
        )
        return if (hasKid) {
            createSignedJwtWithKid(jwtClaimSet)
        } else {
            jwtTestUtils.createSignedJwt(validRsaKey, jwtClaimSet, jwtVersion, headerKeyId = null)
        }
    }

    private fun createSignedJwtWithKid(payload: JWTClaimsSet): SignedJWT {
        val jwt = SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.PS256)
                .type(JOSEObjectType.JWT)
                .keyID(METRIC_TEST_SESSION_JWT_KEY_ID)
                .customParam(VERSION_PARAMETER, jwtVersion)
                .build(),
            payload,
        )
        jwt.sign(RSASSASigner(validRsaKey, setOf(AllowWeakRSAKey.getInstance())))
        return jwt
    }

    private fun assertIncomingSessionJwtKidMetric(
        hasKid: Boolean,
        jwtParseable: Boolean,
        source: Source,
    ) {
        assertThatMetric(IncomingSessionJwtKidPresenceMetric)
            .withLabels(
                Labels.HAS_KID withValue hasKid,
                Labels.JWT_PARSEABLE withValue jwtParseable,
                Labels.SOURCE withValue source,
            )
            .hasCountOf(1)
    }
}
