package com.faire.misk.authentication

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.FakeConfigVars
import com.faire.core.env.overrideParsedConfigValue
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.misk.authentication.metrics.SsoOktaCredentialMetric
import com.faire.misk.authentication.metrics.SsoOktaCredentialMetric.Labels
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.AudienceAccepted
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.EmailMatchesHeader
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.KeyUse
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.jwk.source.RemoteJWKSet
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jose.util.Resource
import com.nimbusds.jose.util.ResourceRetriever
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.URL
import java.util.Base64
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

private const val AUTHORIZATION_HEADER = "Authorization"
private const val EXPECTED_ISSUER = "https://faire.okta.test"
private const val UNEXPECTED_ISSUER = "https://unexpected.okta.test"
private const val EXPECTED_AUDIENCE = "okta-client-a"
private const val SECOND_AUDIENCE = "okta-client-b"
private const val TEST_SUBJECT = "00u-test-user"
private const val TEST_JWKS_URL = "https://faire.okta.test/oauth2/v1/keys"
private const val KEY_ID = "test-key"
private const val OBSERVATION_LOG_MESSAGE = "Observed Okta credentials in SSO authenticator"
private const val EMAIL_HEADER = "X-Forwarded-Email"
private const val TEST_EMAIL = "jane.doe@faire.com"
private const val OTHER_EMAIL = "john.roe@faire.com"
private const val TEST_USER = "jane.doe"

private val SIGNING_KEY: RSAKey = RSAKeyGenerator(2048)
    .keyUse(KeyUse.SIGNATURE)
    .keyID(KEY_ID)
    .algorithm(JWSAlgorithm.RS256)
    .generate()
private val OTHER_SIGNING_KEY: RSAKey = RSAKeyGenerator(2048)
    .keyUse(KeyUse.SIGNATURE)
    .keyID(KEY_ID)
    .algorithm(JWSAlgorithm.RS256)
    .generate()

@TagProductArea(ProductArea.AUTH)
@ExtendWith(TestMetricsExtension::class)
internal class SsoOktaCredentialObserverTest {
    private val clock = TestClock()
    private val configVars = FakeConfigVars().apply {
        overrideConfigValue(BackendConfigKey.OKTA_OAUTH_ISSUER, EXPECTED_ISSUER)
        overrideConfigValue(BackendConfigKey.OKTA_OAUTH_KEYS_URL, TEST_JWKS_URL)
    }
    private val tokenValidator = OktaTokenValidator(clock, configVars).apply {
        publicKeySource = ImmutableJWKSet(JWKSet(SIGNING_KEY.toPublicJWK()))
    }
    private val observer = SsoOktaCredentialObserver(tokenValidator, configVars)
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
    fun `records an absent Authorization header`() {
        val identity = observer.observe(Headers.headersOf(EMAIL_HEADER, TEST_EMAIL))

        assertNoObservationLog()
        assertMetric(outcome = SsoOktaCredentialOutcome.HEADER_ABSENT)
        assertThat(identity).isEqualTo(SsoOktaIdentityObservation.NO_TOKEN)
    }

    @Test
    fun `records a non Bearer service credential as not parseable`() {
        val identity = observer.observe(Headers.headersOf(AUTHORIZATION_HEADER, "Basic opaque-service-credential"))

        assertThat(identity).isEqualTo(SsoOktaIdentityObservation.NO_TOKEN)
        assertObservation(
            outcome = "not_parseable_as_jwt",
            reason = "not_bearer",
            authorizationScheme = "basic",
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
            reason = SsoOktaCredentialReason.NOT_BEARER,
        )
    }

    @Test
    fun `records a malformed Bearer credential as not parseable without loading keys`() {
        val keyLoadCount = AtomicInteger()
        tokenValidator.publicKeySource = countingJwkSource(keyLoadCount)
        val malformedToken = "not-a-jwt"

        val identity = observer.observe(Headers.headersOf(AUTHORIZATION_HEADER, "Bearer $malformedToken"))

        assertThat(identity).isEqualTo(SsoOktaIdentityObservation.NO_TOKEN)
        assertObservation(
            outcome = "not_parseable_as_jwt",
            reason = "malformed_jwt",
            authorizationScheme = "bearer",
            forbiddenSubstrings = listOf(malformedToken),
        )
        assertThat(keyLoadCount.get()).isEqualTo(0)
        assertMetric(
            outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
            reason = SsoOktaCredentialReason.MALFORMED_JWT,
        )
    }

    @Test
    fun `records unreadable JWT claims as not parseable`() {
        val unreadableToken = unreadableJwt()

        observer.observe(Headers.headersOf(AUTHORIZATION_HEADER, "Bearer $unreadableToken"))

        assertObservation(
            outcome = "not_parseable_as_jwt",
            reason = "unreadable_claims",
            authorizationScheme = "bearer",
            forbiddenSubstrings = listOf(unreadableToken),
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
            reason = SsoOktaCredentialReason.UNREADABLE_CLAIMS,
        )
    }

    @Test
    fun `records an unexpected issuer without loading keys`() {
        val keyLoadCount = AtomicInteger()
        tokenValidator.publicKeySource = countingJwkSource(keyLoadCount)
        val token = createToken(issuer = UNEXPECTED_ISSUER)

        observer.observe(Headers.headersOf(AUTHORIZATION_HEADER, "Bearer $token"))

        assertObservation(
            outcome = "unexpected_issuer",
            issuer = UNEXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
            forbiddenSubstrings = listOf(token, TEST_SUBJECT),
        )
        assertThat(keyLoadCount.get()).isEqualTo(0)
        assertMetric(
            outcome = SsoOktaCredentialOutcome.UNEXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a signature validation failure without logging emails or observing identity`() {
        acceptClientIds(EXPECTED_AUDIENCE)
        val token = createToken(signingKey = OTHER_SIGNING_KEY, email = TEST_EMAIL)

        val identity = observer.observe(
            Headers.headersOf(AUTHORIZATION_HEADER, "Bearer $token", EMAIL_HEADER, TEST_EMAIL),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "invalid_signature",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
            forbiddenSubstrings = listOf(token, TEST_SUBJECT, TEST_EMAIL.substringBefore("@")),
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.INVALID_SIGNATURE,
            audience = EXPECTED_AUDIENCE,
        )
        assertThat(identity).isEqualTo(SsoOktaIdentityObservation.NO_TOKEN)
    }

    @Test
    fun `records an expired token as a validation failure with expiry bucket`() {
        acceptClientIds(EXPECTED_AUDIENCE)
        val token = createToken(expirationTime = clock.currentDateTime().minusMinutes(6).toDate(), email = TEST_EMAIL)

        val identity = observer.observe(Headers.headersOf(AUTHORIZATION_HEADER, "Bearer $token"))

        assertThat(identity).isEqualTo(SsoOktaIdentityObservation.NO_TOKEN)
        assertObservation(
            outcome = "failed_validation",
            reason = "expired",
            expiryBucket = "between_5m_and_60m",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
            forbiddenSubstrings = listOf(token, TEST_SUBJECT),
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.EXPIRED,
            expiryBucket = SsoOktaCredentialExpiryBucket.BETWEEN_5M_AND_60M,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a token expired by two hours in the 1h to 8h bucket`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "Bearer ${createToken(expirationTime = clock.currentDateTime().minusHours(2).toDate())}",
            ),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "expired",
            expiryBucket = "between_1h_and_8h",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.EXPIRED,
            expiryBucket = SsoOktaCredentialExpiryBucket.BETWEEN_1H_AND_8H,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a token expired by more than eight hours in the more than 8h bucket`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "Bearer ${createToken(expirationTime = clock.currentDateTime().minusHours(9).toDate())}",
            ),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "expired",
            expiryBucket = "more_than_8h",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.EXPIRED,
            expiryBucket = SsoOktaCredentialExpiryBucket.MORE_THAN_8H,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `accepts a token expired within clock skew as valid`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "Bearer ${createToken(expirationTime = clock.currentDateTime().minusMinutes(4).toDate())}",
            ),
        )

        assertNoObservationLog()
        assertMetric(
            outcome = SsoOktaCredentialOutcome.VALID,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a missing expiration as a validation failure`() {
        observer.observe(
            Headers.headersOf(AUTHORIZATION_HEADER, "Bearer ${createToken(expirationTime = null)}"),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "no_expiration",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.NO_EXPIRATION,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a missing issued time as a validation failure`() {
        observer.observe(
            Headers.headersOf(AUTHORIZATION_HEADER, "Bearer ${createToken(issueTime = null)}"),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "no_issued_time",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.NO_ISSUED_TIME,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records an issued time in the future as a validation failure`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "Bearer ${createToken(issueTime = clock.currentDateTime().plusMinutes(6).toDate())}",
            ),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "invalid_issued_time",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.INVALID_ISSUED_TIME,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a not-yet-valid token as a validation failure`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "Bearer ${createToken(notBeforeTime = clock.currentDateTime().plusMinutes(6).toDate())}",
            ),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "not_yet_valid",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.NOT_YET_VALID,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records a missing audience as a validation failure`() {
        observer.observe(
            Headers.headersOf(AUTHORIZATION_HEADER, "Bearer ${createToken(audience = null)}"),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "no_audience",
            issuer = EXPECTED_ISSUER,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.NO_AUDIENCE,
        )
    }

    @Test
    fun `records a missing subject as a validation failure`() {
        observer.observe(
            Headers.headersOf(AUTHORIZATION_HEADER, "Bearer ${createToken(subject = null)}"),
        )

        assertObservation(
            outcome = "failed_validation",
            reason = "invalid_subject",
            issuer = EXPECTED_ISSUER,
            audience = EXPECTED_AUDIENCE,
        )
        assertMetric(
            outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
            reason = SsoOktaCredentialReason.INVALID_SUBJECT,
            audience = EXPECTED_AUDIENCE,
        )
    }

    @Test
    fun `records validated issuer and normalized audience without a log line`() {
        observer.observe(
            Headers.headersOf(
                AUTHORIZATION_HEADER,
                "bEaReR ${createToken(audience = listOf(SECOND_AUDIENCE, EXPECTED_AUDIENCE, SECOND_AUDIENCE))}",
            ),
        )

        assertNoObservationLog()
        assertMetric(
            outcome = SsoOktaCredentialOutcome.VALID,
            audience = "$EXPECTED_AUDIENCE,$SECOND_AUDIENCE",
        )
    }

    @Test
    fun `does not load keys when the Authorization header is absent`() {
        val keyLoadCount = AtomicInteger()
        tokenValidator.publicKeySource = countingJwkSource(keyLoadCount)

        observer.observe(Headers.headersOf())

        assertNoObservationLog()
        assertThat(keyLoadCount.get()).isEqualTo(0)
        assertMetric(outcome = SsoOktaCredentialOutcome.HEADER_ABSENT)
    }

    @Test
    fun `does not trust the token when no accepted client IDs are configured`() {
        val identity = observeValidToken()

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.NO_CONFIG,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `trusts the token user when every audience is accepted`() {
        acceptClientIds(EXPECTED_AUDIENCE, SECOND_AUDIENCE)

        val identity = observeValidToken(audience = listOf(SECOND_AUDIENCE, EXPECTED_AUDIENCE))

        assertIdentity(
            identity,
            trustedTokenUser = TEST_USER,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `does not trust the token when it also names an untrusted audience`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(audience = listOf(SECOND_AUDIENCE, EXPECTED_AUDIENCE))

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.FALSE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `accepts an audience claim serialized as a single string`() {
        acceptClientIds(EXPECTED_AUDIENCE)
        val token = createToken(email = TEST_EMAIL)
        assertThat(SignedJWT.parse(token).payload.toJSONObject()["aud"]).isEqualTo(EXPECTED_AUDIENCE)

        val identity = observeValidToken(token = token)

        assertIdentity(
            identity,
            trustedTokenUser = TEST_USER,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `does not trust the token when its audience is not configured`() {
        acceptClientIds(SECOND_AUDIENCE)

        val identity = observeValidToken()

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.FALSE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `matches the audience against accepted client IDs exactly`() {
        acceptClientIds(EXPECTED_AUDIENCE.uppercase())

        val identity = observeValidToken()

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.FALSE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `matches the email on the part before the at sign`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(headerEmail = "$TEST_USER@other.test")

        assertIdentity(
            identity,
            trustedTokenUser = TEST_USER,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `trusts the token user and records a mismatch when the header names a different user`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(headerEmail = OTHER_EMAIL)

        assertIdentity(
            identity,
            trustedTokenUser = TEST_USER,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
        )
    }

    @Test
    fun `does not trust the token and records a mismatch when it has no email claim`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(tokenEmail = null)

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
        )
    }

    @Test
    fun `does not trust the token when its email claim has no user part`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(tokenEmail = "@faire.com")

        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
        )
    }

    @Test
    fun `records no_header when the forwarded email header is absent`() {
        acceptClientIds(EXPECTED_AUDIENCE)

        val identity = observeValidToken(headerEmail = null)

        assertIdentity(
            identity,
            trustedTokenUser = TEST_USER,
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.NO_HEADER,
        )
    }

    @Test
    fun `does not trust the token without failing when accepted client IDs are malformed`() {
        configVars.overrideConfigValue(BackendConfigKey.OKTA_SSO_ACCEPTED_CLIENT_IDS, "not-json")

        val identity = observeValidToken()

        assertMetric(
            outcome = SsoOktaCredentialOutcome.VALID,
            audience = EXPECTED_AUDIENCE,
        )
        assertIdentity(
            identity,
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.NO_CONFIG,
            emailMatchesHeader = EmailMatchesHeader.TRUE,
        )
    }

    @Test
    fun `reuses cached remote keys for repeated validation`() {
        val retrievalCount = AtomicInteger()
        val resourceRetriever = ResourceRetriever {
            retrievalCount.incrementAndGet()
            Resource(JWKSet(SIGNING_KEY.toPublicJWK()).toString(), "application/json")
        }
        tokenValidator.publicKeySource = RemoteJWKSet(
            URL(TEST_JWKS_URL),
            resourceRetriever,
        )
        val signedToken = SignedJWT.parse(createToken())

        tokenValidator.validate(signedToken)
        tokenValidator.validate(signedToken)

        assertThat(retrievalCount.get()).isEqualTo(1)
    }

    private fun assertNoObservationLog() {
        assertThat(observationLogEntries()).isEmpty()
    }

    private fun assertObservation(
        outcome: String,
        reason: String = "not_applicable",
        expiryBucket: String? = null,
        issuer: String? = null,
        audience: String? = null,
        authorizationScheme: String? = null,
        forbiddenSubstrings: List<String> = listOf(),
    ) {
        val logEntries = observationLogEntries()
        assertThat(logEntries).hasSize(1)
        val logEntry = logEntries.single()
        val actualMetadata = logEntry.metadata
            .filterKeys { it.startsWith(CustomLogDetails.key("")) }
        val expectedMetadata = CustomLogDetails.metadata(
            buildMap {
                put("authorizationOutcome", outcome)
                put("reason", reason)
                expiryBucket?.let { put("expiryBucket", it) }
                issuer?.let { put("issuer", it) }
                audience?.let { put("audience", it) }
                authorizationScheme?.let { put("authorizationScheme", it) }
            },
        )

        assertThat(actualMetadata).containsExactlyInAnyOrderEntriesOf(expectedMetadata)
        assertThat(logEntry.message).isEqualTo(OBSERVATION_LOG_MESSAGE)
        for (forbiddenSubstring in forbiddenSubstrings) {
            assertThat(logEntry.message).doesNotContain(forbiddenSubstring)
            assertThat(actualMetadata.values.map { it.toString() }).noneMatch { it.contains(forbiddenSubstring) }
        }
    }

    private fun assertMetric(
        outcome: SsoOktaCredentialOutcome,
        reason: SsoOktaCredentialReason = SsoOktaCredentialReason.NOT_APPLICABLE,
        expiryBucket: SsoOktaCredentialExpiryBucket = SsoOktaCredentialExpiryBucket.NOT_APPLICABLE,
        audience: String = SsoOktaCredentialMetric.NONE_AUDIENCE,
    ) {
        assertThatMetric(SsoOktaCredentialMetric)
            .withLabels(
                Labels.OUTCOME withValue outcome,
                Labels.REASON withValue reason,
                Labels.EXPIRY_BUCKET withValue expiryBucket,
                Labels.AUDIENCE withValue audience,
            )
            .hasCountOf(1)
    }

    private fun acceptClientIds(vararg clientIds: String) {
        configVars.overrideParsedConfigValue(BackendConfigKey.OKTA_SSO_ACCEPTED_CLIENT_IDS, clientIds.toList())
    }

    private fun observeValidToken(
        audience: List<String> = listOf(EXPECTED_AUDIENCE),
        tokenEmail: String? = TEST_EMAIL,
        headerEmail: String? = TEST_EMAIL,
        token: String = createToken(audience = audience, email = tokenEmail),
    ): SsoOktaIdentityObservation {
        val headers = Headers.Builder()
            .add(AUTHORIZATION_HEADER, "Bearer $token")
        if (headerEmail != null) {
            headers.add(EMAIL_HEADER, headerEmail)
        }
        return observer.observe(headers.build())
    }

    private fun assertIdentity(
        identity: SsoOktaIdentityObservation,
        trustedTokenUser: String?,
        audienceAccepted: AudienceAccepted,
        emailMatchesHeader: EmailMatchesHeader,
    ) {
        assertThat(identity).isEqualTo(
            SsoOktaIdentityObservation(
                trustedTokenUser = trustedTokenUser,
                audienceAccepted = audienceAccepted,
                emailMatchesHeader = emailMatchesHeader,
            ),
        )
    }

    private fun observationLogEntries() = TestInfoAppender.takeLastEntriesContaining {
        it.message == OBSERVATION_LOG_MESSAGE
    }

    private fun countingJwkSource(keyLoadCount: AtomicInteger): JWKSource<SecurityContext> =
        JWKSource { _, _ ->
            keyLoadCount.incrementAndGet()
            listOf()
        }

    private fun unreadableJwt(): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"RS256","kid":"$KEY_ID"}""".toByteArray())
        val payload = encoder.encodeToString("not-json".toByteArray())
        return "$header.$payload.sig"
    }

    private fun createToken(
        signingKey: RSAKey = SIGNING_KEY,
        issuer: String = EXPECTED_ISSUER,
        audience: List<String>? = listOf(EXPECTED_AUDIENCE),
        expirationTime: Date? = clock.currentDateTime().plusHours(1).toDate(),
        issueTime: Date? = clock.currentDateTime().minusMinutes(1).toDate(),
        notBeforeTime: Date? = null,
        subject: String? = TEST_SUBJECT,
        email: String? = null,
    ): String {
        val claimsBuilder = JWTClaimsSet.Builder().issuer(issuer)
        if (email != null) {
            claimsBuilder.claim("email", email)
        }
        if (expirationTime != null) {
            claimsBuilder.expirationTime(expirationTime)
        }
        if (issueTime != null) {
            claimsBuilder.issueTime(issueTime)
        }
        if (notBeforeTime != null) {
            claimsBuilder.notBeforeTime(notBeforeTime)
        }
        if (subject != null) {
            claimsBuilder.subject(subject)
        }
        if (audience != null) {
            claimsBuilder.audience(audience)
        }

        val signedToken = SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(KEY_ID)
                .build(),
            claimsBuilder.build(),
        )
        signedToken.sign(RSASSASigner(signingKey))
        return signedToken.serialize()
    }
}
