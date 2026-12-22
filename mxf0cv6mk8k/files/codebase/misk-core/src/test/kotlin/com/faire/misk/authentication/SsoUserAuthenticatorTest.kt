package com.faire.misk.authentication

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.FakeConfigVars
import com.faire.core.env.overrideParsedConfigValue
import com.faire.core.http.InternalServicesUtils
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.misk.authentication.AuthenticatorSettings.SSO_IDENTITY_FROM_OKTA_TOKEN
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.AudienceAccepted
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.EmailMatchesHeader
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.IdentitySource
import com.faire.settings.Settings
import com.google.common.net.HttpHeaders
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import misk.web.FakeHttpCall
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.Optional

private const val ISSUER = "https://faire.okta.test"
private const val OKTA_CLIENT_ID = "okta-client"
private const val TOKEN_EMAIL = "jane.doe@faire.com"
private const val TOKEN_USER = "jane.doe"
private const val HEADER_EMAIL = "john.roe@faire.com"
private const val HEADER_USER = "john.roe"
private const val HEADER_FALLBACK_LOG_MESSAGE = "SSO identity resolved from forwarded identity headers"
private const val NODE_USER_AGENT = "node-fetch/1.0"
private const val PR_BOT_IDENTITY = "pr-bot.default.serviceaccount.identity.linkerd.cluster.local"
private const val BASIC_CREDENTIAL = "c2VjcmV0LWNyZWRlbnRpYWw="
private const val UNPARSEABLE_BEARER_TOKEN = "not-a-jwt-secret"

private val SIGNING_KEY: RSAKey = RSAKeyGenerator(2048)
    .keyUse(KeyUse.SIGNATURE)
    .keyID("sso-user-authenticator-test-key")
    .algorithm(JWSAlgorithm.RS256)
    .generate()

@TagProductArea(ProductArea.AUTH)
@ExtendWith(TestMetricsExtension::class)
internal class SsoUserAuthenticatorTest {
    private val clock = TestClock()
    private val configVars = FakeConfigVars().apply {
        overrideConfigValue(BackendConfigKey.OKTA_OAUTH_ISSUER, ISSUER)
        overrideParsedConfigValue(BackendConfigKey.OKTA_SSO_ACCEPTED_CLIENT_IDS, listOf(OKTA_CLIENT_ID))
    }
    private val observer = SsoOktaCredentialObserver(
        oktaTokenValidator = OktaTokenValidator(clock, configVars).apply {
            publicKeySource = ImmutableJWKSet(JWKSet(SIGNING_KEY.toPublicJWK()))
        },
        configVars = configVars,
    )
    private val failingSettings = mockk<Settings> {
        every { get(SSO_IDENTITY_FROM_OKTA_TOKEN) } throws IllegalStateException("settings unavailable")
    }
    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUpLogging() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestInfoAppender.reset()
    }

    @AfterEach
    fun tearDownLogging() {
        Logger.filterLogLevel = previousLogLevel
        TestInfoAppender.reset()
    }

    @Test
    fun `authenticates a header-only caller when the setting cannot be read`() {
        val caller = authenticate(
            headers = Headers.headersOf(SsoUserAuthenticator.EMAIL_HEADER, HEADER_EMAIL),
            settings = Optional.of(failingSettings),
        )

        assertThat(caller?.user).isEqualTo(HEADER_USER)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.NO_TOKEN,
            emailMatchesHeader = EmailMatchesHeader.NO_TOKEN,
            identitySource = IdentitySource.HEADER_FALLBACK,
        )
    }

    @Test
    fun `uses token identity by default when the setting cannot be read`() {
        val caller = authenticate(
            headers = tokenAndHeaderEmail(),
            settings = Optional.of(failingSettings),
        )

        assertThat(caller?.user).isEqualTo(TOKEN_USER)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
            identitySource = IdentitySource.TOKEN,
        )
    }

    @Test
    fun `uses token identity by default when settings are not bound`() {
        val caller = authenticate(headers = tokenAndHeaderEmail(), settings = Optional.empty())

        assertThat(caller?.user).isEqualTo(TOKEN_USER)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
            identitySource = IdentitySource.TOKEN,
        )
    }

    @Test
    fun `logs header fallback request context without identity or query values`() {
        val caller = authenticate(
            headers = Headers.headersOf(
                SsoUserAuthenticator.EMAIL_HEADER,
                HEADER_EMAIL,
                HttpHeaders.USER_AGENT,
                NODE_USER_AGENT,
            ),
            settings = Optional.empty(),
            url = "https://absent-scheme.tools.test/api/users?email=$HEADER_EMAIL".toHttpUrl(),
            dispatchMechanism = DispatchMechanism.POST,
        )

        assertThat(caller?.user).isEqualTo(HEADER_USER)
        assertHeaderFallbackLog(
            expectedFields = mapOf(
                "host" to "absent-scheme.tools.test",
                "httpMethod" to "POST",
                "path" to "/api/users",
                "userAgent" to NODE_USER_AGENT,
                "authorizationScheme" to "absent",
            ),
            forbiddenSubstrings = listOf(HEADER_EMAIL, HEADER_USER, "email="),
        )
    }

    @Test
    fun `logs the calling service and basic scheme without the credential`() {
        authenticate(
            headers = Headers.headersOf(
                SsoUserAuthenticator.USER_HEADER,
                HEADER_USER,
                InternalServicesUtils.SERVICE_HEADER,
                PR_BOT_IDENTITY,
                HttpHeaders.AUTHORIZATION,
                "Basic $BASIC_CREDENTIAL",
            ),
            settings = Optional.empty(),
            url = "https://basic-scheme.tools.test/api/pulls".toHttpUrl(),
        )

        assertHeaderFallbackLog(
            expectedFields = mapOf(
                "host" to "basic-scheme.tools.test",
                "httpMethod" to "GET",
                "path" to "/api/pulls",
                "callingService" to "pr-bot",
                "authorizationScheme" to "basic",
            ),
            forbiddenSubstrings = listOf(HEADER_USER, BASIC_CREDENTIAL),
        )
    }

    @Test
    fun `logs the bearer scheme when an unparseable bearer token falls back to headers`() {
        authenticate(
            headers = Headers.headersOf(
                SsoUserAuthenticator.EMAIL_HEADER,
                HEADER_EMAIL,
                HttpHeaders.AUTHORIZATION,
                "Bearer $UNPARSEABLE_BEARER_TOKEN",
            ),
            settings = Optional.empty(),
            url = "https://bearer-scheme.tools.test/".toHttpUrl(),
        )

        assertHeaderFallbackLog(
            expectedFields = mapOf(
                "host" to "bearer-scheme.tools.test",
                "httpMethod" to "GET",
                "path" to "/",
                "authorizationScheme" to "bearer",
            ),
            forbiddenSubstrings = listOf(HEADER_EMAIL, HEADER_USER, UNPARSEABLE_BEARER_TOKEN),
        )
    }

    @Test
    fun `does not log header fallback when identity comes from the token`() {
        authenticate(
            headers = tokenAndHeaderEmail(),
            settings = Optional.empty(),
            url = "https://token-identity.tools.test/".toHttpUrl(),
        )

        assertThat(headerFallbackLogEntries()).isEmpty()
    }

    @Test
    fun `does not log header fallback when no identity is present`() {
        val caller = authenticate(
            headers = Headers.headersOf(),
            settings = Optional.empty(),
            url = "https://no-identity.tools.test/".toHttpUrl(),
        )

        assertThat(caller).isNull()
        assertThat(headerFallbackLogEntries()).isEmpty()
    }

    @Test
    fun `rate limits header fallback logs per host and calling service`() {
        val firstHostUrl = "https://rate-limited.tools.test/".toHttpUrl()
        val secondHostUrl = "https://rate-limited-other.tools.test/".toHttpUrl()
        val headerOnly = Headers.headersOf(SsoUserAuthenticator.EMAIL_HEADER, HEADER_EMAIL)
        val headerFromPrBot = Headers.headersOf(
            SsoUserAuthenticator.EMAIL_HEADER,
            HEADER_EMAIL,
            InternalServicesUtils.SERVICE_HEADER,
            PR_BOT_IDENTITY,
        )

        authenticate(headers = headerOnly, settings = Optional.empty(), url = firstHostUrl)
        authenticate(headers = headerOnly, settings = Optional.empty(), url = firstHostUrl)
        authenticate(headers = headerFromPrBot, settings = Optional.empty(), url = firstHostUrl)
        authenticate(headers = headerFromPrBot, settings = Optional.empty(), url = firstHostUrl)
        authenticate(headers = headerOnly, settings = Optional.empty(), url = secondHostUrl)

        val loggedHostsAndServices = headerFallbackLogEntries().map {
            it.metadata[CustomLogDetails.key("host")] to it.metadata[CustomLogDetails.key("callingService")]
        }
        assertThat(loggedHostsAndServices).containsExactlyInAnyOrder(
            "rate-limited.tools.test" to null,
            "rate-limited.tools.test" to "pr-bot",
            "rate-limited-other.tools.test" to null,
        )
    }

    private fun authenticate(
        headers: Headers,
        settings: Optional<Settings>,
        url: HttpUrl = "https://default.tools.test/".toHttpUrl(),
        dispatchMechanism: DispatchMechanism = DispatchMechanism.GET,
    ) = SsoUserAuthenticator(
        currentHttpCall = ActionScoped.of(
            FakeHttpCall(url = url, dispatchMechanism = dispatchMechanism, requestHeaders = headers),
        ),
        ssoOktaCredentialObserver = observer,
        settings = settings,
    ).getAuthenticatedCaller()

    private fun headerFallbackLogEntries() = TestInfoAppender.takeLastEntriesContaining {
        it.message == HEADER_FALLBACK_LOG_MESSAGE
    }

    private fun assertHeaderFallbackLog(expectedFields: Map<String, String>, forbiddenSubstrings: List<String>) {
        val logEntry = headerFallbackLogEntries().single()
        val customMetadata = logEntry.metadata.filterKeys { it.startsWith(CustomLogDetails.key("")) }

        assertThat(customMetadata).containsExactlyInAnyOrderEntriesOf(CustomLogDetails.metadata(expectedFields))
        for (forbiddenSubstring in forbiddenSubstrings) {
            assertThat(logEntry.message).doesNotContain(forbiddenSubstring)
            assertThat(logEntry.metadata.values.map { it.toString() }).noneMatch { it.contains(forbiddenSubstring) }
        }
    }

    private fun tokenAndHeaderEmail(): Headers = Headers.headersOf(
        "Authorization",
        "Bearer ${createToken()}",
        SsoUserAuthenticator.EMAIL_HEADER,
        HEADER_EMAIL,
    )

    private fun assertIdentityMetric(
        audienceAccepted: AudienceAccepted,
        emailMatchesHeader: EmailMatchesHeader,
        identitySource: IdentitySource,
    ) {
        assertThatMetric(SsoOktaIdentityMetric)
            .withLabels(
                SsoOktaIdentityMetric.Labels.AUDIENCE_ACCEPTED withValue audienceAccepted,
                SsoOktaIdentityMetric.Labels.EMAIL_MATCHES_HEADER withValue emailMatchesHeader,
                SsoOktaIdentityMetric.Labels.IDENTITY_SOURCE withValue identitySource,
            )
            .hasCountOf(1)
    }

    private fun createToken(): String {
        val now = clock.currentDateTime()
        val claims = JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(OKTA_CLIENT_ID)
            .subject("00u-sso-user-authenticator-test")
            .claim("email", TOKEN_EMAIL)
            .issueTime(now.minusMinutes(1).toDate())
            .expirationTime(now.plusHours(1).toDate())
            .build()
        val signedToken = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.keyID).build(), claims)
        signedToken.sign(RSASSASigner(SIGNING_KEY))
        return signedToken.serialize()
    }
}
