package com.faire.misk.sessions

import com.faire.api.ApiException
import com.faire.app.AppHeaders
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.AccessTokenHeaders
import com.faire.core.session.CookieData
import com.faire.core.session.SessionCookieCodec
import com.faire.core.session.SessionData.Companion.ROBOT_SESSION_ACCESS_TOKEN
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import com.faire.core.session.SessionData.Companion.WEB_SESSION_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_COOKIE_MAX_AGE_SECONDS
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME
import com.faire.core.session.SessionData.Companion.fromUserSessionData
import com.faire.core.session.SessionSettings
import com.faire.core.session.SessionSettings.ISSUE_JWT_VERSION
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.session.jwt.JwtTestUtils
import com.faire.core.session.jwt.TestSessionPrivateKeySourceProvider
import com.faire.core.session.jwt.TestSessionPublicKeySourceProvider
import com.faire.core.time.TestClock
import com.faire.e2e.EndToEndTesting
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskWebActionsModule
import com.faire.misk.TestMiskWebActionsModule.Companion.STRING_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.CHECK_CI_TOOL_SESSION_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.CHECK_ROBOT_SESSION_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.MISSING_USER_SESSION_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.NO_USER_SESSION_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.OPTIONAL_USER_SESSION_GET_AUTH_TOKEN_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.OPTIONAL_USER_SESSION_GET_USER_TOKEN_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.OPTIONAL_USER_SESSION_WITH_ALLOW_ROLES_GET_USER_TOKEN_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.OPTIONAL_USER_SESSION_WITH_REQUIRED_CAPABILITIES_GET_USER_TOKEN_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.RETURN_AUTH_TOKEN_PATH
import com.faire.misk.sessions.ActionScopedSessionDataProviderTestAction.Companion.RETURN_USER_TOKEN_PATH
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_JWT
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_SESSIONS
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.data.UserRole
import com.faire.secret_config_vars.CoreSecretConfigKey
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.faire.sessions.FakeSessionsS2sClient
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Module
import com.google.inject.util.Modules
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import jakarta.inject.Inject
import jdk.internal.net.http.common.Log.headers
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebActionModule
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.security.Security
import java.time.Duration
import javax.ws.rs.core.HttpHeaders
import javax.ws.rs.core.HttpHeaders.COOKIE
import kotlin.properties.Delegates

private const val TEST_SESSION_JWT_KEY_ID = "defaultTestKey"

@TagProductArea(ProductArea.WEBSERVER)
@MiskTest(startService = true)
internal class SessionsBasedActionScopedSessionDataProviderTest :
    ActionScopedSessionDataProviderBaseTest(READ_WRITE_VIA_SESSIONS)

@TagProductArea(ProductArea.WEBSERVER)
@MiskTest(startService = true)
internal class JwtBasedActionScopedSessionDataProviderTest :
    ActionScopedSessionDataProviderBaseTest(READ_WRITE_VIA_JWT)

@TagProductArea(ProductArea.WEBSERVER)
internal abstract class ActionScopedSessionDataProviderBaseTest(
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
    private lateinit var secretConfigVars: FakeSecretConfigVars

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var sessionsS2sClient: FakeSessionsS2sClient

    @Inject
    private lateinit var cookieCodec: SessionCookieCodec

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
        .keyID(TEST_SESSION_JWT_KEY_ID)
        .algorithm(JWSAlgorithm.PS256)
        .keyUse(KeyUse.SIGNATURE)
        .generate()

    @BeforeEach
    fun setup() {
        sessionPublicKeySourceProvider.overridePublicKeySet(JWKSet(validRsaKey.toPublicJWK()))
        sessionPrivateKeySourceProvider.overridePrivateKey(validRsaKey)
        jwtVersion = settings.get(ISSUE_JWT_VERSION)
        settingsMutator.writeSingleValue(
            SessionSettings.USER_SESSION_DURATIONS, // not set by default in test env
            USER_SESSION_DURATIONS.metadata.defaultValue,
        )
        settingsMutator.writeSingleValue(SessionSettings.RECORD_SESSION_JWT_KID_METRIC_260428, false)
    }

    @Test
    fun `session cookie is set when request lacks one`() {
        val response = endpointInvoker.invoke(path = STRING_PATH, sessionHeaderValue = null)
        assertThat(response.code).isEqualTo(200)

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNotNull()
        assertThat(setCookieHeader).containsSequence(WEB_SESSION_COOKIE_NAME)
        assertThat(setCookieHeader).containsSequence("HttpOnly")
    }

    @Test
    fun `x-if-wsat is set when request lacks one`() {
        val response = endpointInvoker.invoke(
            path = STRING_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Origin" to AppHeaders.APP_ID_CHROME_EXTENSION),
        )
        assertThat(response.code).isEqualTo(200)
        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        val cookie = setCookieHeader!!.split(";")[0].split("=")[1]

        val wsatHeader = response.headers[WEB_REQUEST_SESSION_HEADER]
        assertThat(wsatHeader).isNotNull()
        assertThat(wsatHeader).isEqualTo(cookie)
    }

    @Test
    fun `session cookie is secure in production`() {
        env.of(PRODUCTION) {
            val response = endpointInvoker.invoke(path = STRING_PATH, sessionHeaderValue = null)
            assertThat(response.code).isEqualTo(200)

            val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
            assertThat(setCookieHeader).isNotNull()
            assertThat(setCookieHeader).containsSequence(WEB_SESSION_COOKIE_NAME)
            assertThat(setCookieHeader).containsSequence("HttpOnly")
            assertThat(setCookieHeader).containsSequence("Secure")
        }
    }

    @Test
    fun `session cookie is set with SameSite=Lax`() {
        val response = endpointInvoker.invoke(path = STRING_PATH, sessionHeaderValue = null)
        assertThat(response.code).isEqualTo(200)

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNotNull()
        assertThat(setCookieHeader).containsSequence(WEB_SESSION_COOKIE_NAME)
        assertThat(setCookieHeader).containsSequence("SameSite=Lax")
    }

    @Test
    fun `session cookie is not set if request includes a valid session`() {
        val response = endpointInvoker.invoke(STRING_PATH)
        assertThat(response.code).isEqualTo(200)

        assertThat(response.headers[HttpHeaders.SET_COOKIE]).isNull()
    }

    @Test
    fun `session cookie is set if request includes an invalid session`() {
        val response = endpointInvoker.invoke(path = STRING_PATH, sessionHeaderValue = "this-is-invalid")
        assertThat(response.code).isEqualTo(200)

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNotNull()
        assertThat(setCookieHeader).containsSequence(WEB_SESSION_COOKIE_NAME)
    }

    @Test
    fun `session cookie is not HttpOnly for requests from e2e tests`() {
        val authToken = "super secret auth token"

        secretConfigVars.overrideSecret(CoreSecretConfigKey.E2E_AUTH_TOKEN, authToken)

        val response = endpointInvoker.invoke(
            path = STRING_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(EndToEndTesting.E2E_AUTH_HEADER to authToken),
        )
        assertThat(response.code).isEqualTo(200)

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNotNull()
        assertThat(setCookieHeader).containsSequence(WEB_SESSION_COOKIE_NAME)
        assertThat(setCookieHeader).doesNotContain("HttpOnly")
    }

    @Test
    fun `session cookie is not set if session access header contains robot token`() {
        val response = endpointInvoker.invoke(path = STRING_PATH, sessionHeaderValue = ROBOT_SESSION_ACCESS_TOKEN)
        assertThat(response.code).isEqualTo(200)

        assertThat(response.headers[HttpHeaders.SET_COOKIE]).isNull()
    }

    @Test
    fun `dev cookie is updated when session cookie is updated until it should be expired`() {
        val sessionCookieValue = cookieCodec.encode(CookieData("SESSION_TOKEN"))
        val expirationTime = clock.currentTimeSeconds() + WEB_SESSION_STAGING_ONLY_COOKIE_MAX_AGE_SECONDS

        val cookieHeaderValue = "$WEB_SESSION_STAGING_ONLY_COOKIE_NAME=$sessionCookieValue;" +
            "$WEB_SESSION_STAGING_ONLY_EXPIRATION_COOKIE_NAME=$expirationTime"

        val response = endpointInvoker.invoke(
            path = STRING_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(COOKIE to cookieHeaderValue),
        )
        assertThat(response.code).isEqualTo(200)

        with(response.headers[HttpHeaders.SET_COOKIE]!!) {
            assertThat(this).containsSequence(WEB_SESSION_STAGING_ONLY_COOKIE_NAME)
            assertThat(this).containsSequence("Secure")
            assertThat(this).containsSequence("SameSite=None")
            assertThat(this).containsSequence("Max-Age=43200")
        }

        clock.advance(Duration.ofSeconds(WEB_SESSION_STAGING_ONLY_COOKIE_MAX_AGE_SECONDS))

        val responseNotExpired = endpointInvoker.invoke(
            path = STRING_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(COOKIE to cookieHeaderValue),
        )

        with(responseNotExpired.headers[HttpHeaders.SET_COOKIE]!!) {
            assertThat(this).containsSequence(WEB_SESSION_STAGING_ONLY_COOKIE_NAME)
            assertThat(this).containsSequence("Secure")
            assertThat(this).containsSequence("SameSite=None")
            assertThat(this).containsSequence("Max-Age=43200")
        }

        clock.advance(Duration.ofSeconds(1))

        val responseExpired = endpointInvoker.invoke(
            path = STRING_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(COOKIE to cookieHeaderValue),
        )

        assertThat(responseExpired.headers[HttpHeaders.SET_COOKIE]!!).doesNotContain(WEB_SESSION_STAGING_ONLY_COOKIE_NAME)
    }

    @Test
    fun `endpoints can force all sessions to be robot`() {
        val response = endpointInvoker.invoke(
            path = CHECK_ROBOT_SESSION_PATH,
            sessionHeaderValue = null,
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("true")

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNull()
    }

    @Test
    fun `endpoints without @UserSession won't create a user session`() {
        val response = endpointInvoker.invoke(
            path = MISSING_USER_SESSION_PATH,
            sessionHeaderValue = null,
            service = "backend",
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("null")
    }

    @Test
    fun `endpoints without @UserSession won't read a user session when config var is enabled`() {
        with(
            endpointInvoker.invoke(
                path = MISSING_USER_SESSION_PATH,
                sessionHeaderValue = ROBOT_SESSION_ACCESS_TOKEN,
                service = "backend",
            ),
        ) {
            assertThat(code).isEqualTo(200)
            assertThat(body.string()).isEqualTo("null")
        }
    }

    @Test
    fun `endpoints with @UserSession set to optional won't error out if user session is missing`() {
        val noSessionResponse = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
        )
        assertThat(noSessionResponse.body.string()).isEqualTo("No user token")
        assertThat(noSessionResponse.headers["Set-Cookie"]).isNull()

        val sessionToken = "SESSION_TOKEN"
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    UserSessionData(
                        user_token = "u_123",
                        session_token = sessionToken,
                    ),
                ),
            ),
        )

        val cookie = cookieCodec.encode(CookieData(sessionToken))

        val response = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(WEB_REQUEST_SESSION_HEADER to cookie),
        )
        assertThat(response.body.string()).isEqualTo("u_123")
    }

    @Test
    fun `endpoints @UserSession set to optional with allowed roles set error out if missing user session`() {
        val sessionToken = "SESSION_TOKEN"
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    UserSessionData(
                        user_token = "u_123",
                        session_token = sessionToken,
                        roles = listOf(UserRole.RETAILER),
                    ),
                ),
            ),
        )
        val cookie = cookieCodec.encode(CookieData(sessionToken))

        // Endpoint with allow role set without user session
        val errorSessionResponseWithAllowedRole = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_WITH_ALLOW_ROLES_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
        )
        assertThat(errorSessionResponseWithAllowedRole.code).isEqualTo(401)
        assertThat(errorSessionResponseWithAllowedRole.headers["Set-Cookie"]).isNull()

        // Endpoint with allow role set with user session
        val responseWithAllowedRole = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_WITH_ALLOW_ROLES_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(WEB_REQUEST_SESSION_HEADER to cookie),
        )
        assertThat(responseWithAllowedRole.body.string()).isEqualTo("u_123")
    }

    @Test
    fun `endpoints @UserSession set to optional with required capabilities set error out if missing user session`() {
        val sessionToken = "SESSION_TOKEN"
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    UserSessionData(
                        user_token = "u_123",
                        session_token = sessionToken,
                        roles = listOf(UserRole.RETAILER),
                    ),
                ),
            ),
        )

        val cookie = cookieCodec.encode(CookieData(sessionToken))

        // Endpoint with required capabilities set without user session
        val errorSessionResponseWithCapabilities = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_WITH_REQUIRED_CAPABILITIES_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
        )
        assertThat(errorSessionResponseWithCapabilities.code).isEqualTo(401)
        assertThat(errorSessionResponseWithCapabilities.headers["Set-Cookie"]).isNull()

        // Endpoint with required capabilities set with user session
        val responseWithCapabilities = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_WITH_REQUIRED_CAPABILITIES_GET_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(WEB_REQUEST_SESSION_HEADER to cookie),
        )
        assertThat(responseWithCapabilities.code).isEqualTo(403)
        assertThat(errorSessionResponseWithCapabilities.headers["Set-Cookie"]).isNull()
    }

    @Test
    fun `jwts not issued by Faire in the Authorization header are ignored`() {
        val someOtherRSAKey = RSAKeyGenerator(1024, true)
            .algorithm(JWSAlgorithm.PS256)
            .keyUse(KeyUse.SIGNATURE)
            .generate()
        val shopifyJWTClaimsSet = JWTClaimsSet.parse(
            """
          {
            "iss": "https://artbox-amy-test.myshopify.com/admin",
            "dest": "https://artbox-amy-test.myshopify.com",
            "aud": "value",
            "sub": "74355802217",
            "exp": 1686229274,
            "nbf": 1686229214,
            "iat": 1686229214,
            "jti": "some-jti",
            "sid": "blahblahblah"
          }
            """.trimIndent(),
        )

        val shopifyJWT = jwtTestUtils.createSignedJwt(someOtherRSAKey, shopifyJWTClaimsSet, jwtVersion)

        val response = endpointInvoker.invoke(
            path = RETURN_USER_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Authorization" to "Bearer $shopifyJWT"),
        )
        assertThat(response.body.string()).isEqualTo("No user token")
    }

    @Test
    fun `auth token is set`() {
        val sessionToken = "SESSION_TOKEN"
        val sessionDataProto = UserSessionData(
            user_token = "u_123abc",
            session_token = sessionToken,
        )
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    sessionDataProto,
                ),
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
        val jwt = jwtTestUtils.createSignedJwt(validRsaKey, jwtClaimSet, jwtVersion)

        val response = endpointInvoker.invoke(
            path = RETURN_AUTH_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${jwt.serialize()}"),
        )
        assertThat(response.code).isEqualTo(200)
        val parsedJwt = SignedJWT.parse(response.body.string()).jwtClaimsSet
        // can't do a raw compare cause the fields are sometimes in a different order
        assertThat(parsedJwt.getClaim("u")).isEqualTo(jwtClaimSet.getClaim("u"))
        assertThat(parsedJwt.getClaim("s")).isEqualTo(jwtClaimSet.getClaim("s"))
    }

    @Test
    fun `auth token is set for new sessions`() {
        val response = endpointInvoker.invoke(
            path = RETURN_AUTH_TOKEN_PATH,
            sessionHeaderValue = null,
        )
        assertThat(response.code).isEqualTo(200)
        val jwt = response.headers["Set-Cookie"]!!.split(";")[0].split("=")[1]
        val responseBody = response.body.string()
        assertThat(responseBody).isNotNull()
        assertThat(jwt).isEqualTo(responseBody)
        val parsedJwt = SignedJWT.parse(jwt).jwtClaimsSet
        assertThat(parsedJwt.getClaim("u")).isNull() // not logged in
        assertThat(parsedJwt.getClaim("s")).isNotNull() // not logged in
    }

    @Test
    fun `auth token wont set for new sessions if @UserSession set to optional`() { //
        // Without session
        val noAuthTokenResponse = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_GET_AUTH_TOKEN_PATH,
            sessionHeaderValue = null,
        )
        assertThat(noAuthTokenResponse.code).isEqualTo(200)
        assertThat(noAuthTokenResponse.headers["Set-Cookie"]).isNull()
        assertThat(noAuthTokenResponse.body.string()).isEqualTo("No auth token")

        // With a session
        val sessionToken = "SESSION_TOKEN"
        val sessionDataProto = UserSessionData(
            user_token = "u_123abc",
            session_token = sessionToken,
        )
        sessionsS2sClient.UpsertSession().executeBlocking(
            UpsertUserSessionDataRequest(
                data_ = listOf(
                    sessionDataProto,
                ),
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
        val jwt = jwtTestUtils.createSignedJwt(validRsaKey, jwtClaimSet, jwtVersion)

        val response = endpointInvoker.invoke(
            path = OPTIONAL_USER_SESSION_GET_AUTH_TOKEN_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf("Cookie" to "$WEB_SESSION_COOKIE_NAME=${jwt.serialize()}"),
        )
        assertThat(response.code).isEqualTo(200)
        val parsedJwt = SignedJWT.parse(response.body.string()).jwtClaimsSet
        // can't do a raw compare cause the fields are sometimes in a different order
        assertThat(parsedJwt.getClaim("u")).isEqualTo(jwtClaimSet.getClaim("u"))
        assertThat(parsedJwt.getClaim("s")).isEqualTo(jwtClaimSet.getClaim("s"))
    }

    @Test
    fun `sessions authenticated using X-CI-TOKEN get a CI Tool session`() {
        val ciAuthToken = "somebigrandomstringofcharacters2"
        secretConfigVars.overrideSecret(CoreSecretConfigKey.CI_AUTH_TOKEN, ciAuthToken)

        val response = endpointInvoker.invoke(
            path = CHECK_CI_TOOL_SESSION_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(AccessTokenHeaders.CI_ACCESS_TOKEN to ciAuthToken),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("true")

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNull()
    }

    @Test
    fun `sessions are not authenticated using X-CI-TOKEN with the wrong value`() {
        secretConfigVars.overrideSecret(CoreSecretConfigKey.CI_AUTH_TOKEN, "somebigrandomstringofcharacters2")

        val response = endpointInvoker.invoke(
            path = CHECK_CI_TOOL_SESSION_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(AccessTokenHeaders.CI_ACCESS_TOKEN to "this is an invalid token"),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("false")

        val setCookieHeader = response.headers[HttpHeaders.SET_COOKIE]
        assertThat(setCookieHeader).isNull()
    }

    @Test
    fun `an empty X-CI-TOKEN does not get a CI Tool session`() {
        secretConfigVars.overrideSecret(CoreSecretConfigKey.CI_AUTH_TOKEN, "")

        val response = endpointInvoker.invoke(
            path = CHECK_CI_TOOL_SESSION_PATH,
            sessionHeaderValue = null,
            headers = httpHeadersOf(AccessTokenHeaders.CI_ACCESS_TOKEN to ""),
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("false")
    }

    @Test
    fun `endpoints with @NoSession wont have access to session data`() {
        val response = endpointInvoker.invoke(
            path = NO_USER_SESSION_PATH,
            sessionHeaderValue = null,
            service = "backend",
        )
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo("No session")
    }
}
