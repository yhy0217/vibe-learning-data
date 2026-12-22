package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.overrideParsedConfigValue
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.Clock
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.authentication.AuthenticatorSettings.SSO_IDENTITY_FROM_OKTA_TOKEN
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.AudienceAccepted
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.EmailMatchesHeader
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.IdentitySource
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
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
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OKTA_CLIENT_ID = "okta-sso-client"
private const val TOKEN_EMAIL = "jane.doe@faire.com"
private const val TOKEN_USER = "jane.doe"
private const val HEADER_EMAIL = "john.roe@faire.com"
private const val HEADER_USER = "john.roe"

private val SIGNING_KEY: RSAKey = RSAKeyGenerator(2048)
    .keyUse(KeyUse.SIGNATURE)
    .keyID("sso-user-auth-test-key")
    .algorithm(JWSAlgorithm.RS256)
    .generate()

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class SsoUserAuthTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var oktaTokenValidator: OktaTokenValidator

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUpOktaTokens() {
        oktaTokenValidator.publicKeySource = ImmutableJWKSet(JWKSet(SIGNING_KEY.toPublicJWK()))
        configVars.overrideParsedConfigValue(BackendConfigKey.OKTA_SSO_ACCEPTED_CLIENT_IDS, listOf(OKTA_CLIENT_ID))
    }

    @AfterEach
    fun restoreTokenIdentity() {
        settingsMutator.writeSingleValue(SSO_IDENTITY_FROM_OKTA_TOKEN, true)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when groups are not validated`() {
        assertThat(
            endpointInvoker.invoke(
                path = "/prefix$PATH_REQUIRING_USER_ACCESS",
                headers = httpHeadersOf(
                    "X-Forwarded-User" to "123",
                    "Authorization" to "Bearer not-a-jwt",
                ),
            ).code,
        ).isEqualTo(200)
        val observationLogs = TestInfoAppender.takeLastEntriesContaining {
            it.message == "Observed Okta credentials in SSO authenticator"
        }
        assertThat(observationLogs).hasSize(1)
        with(observationLogs.single()) {
            assertThat(message).doesNotContain("not-a-jwt")
            assertThat(metadata.values.map { it.toString() }).noneMatch { it.contains("not-a-jwt") }
        }
        assertDetailsLogged(path = PATH_REQUIRING_USER_ACCESS, allowed = true)
    }

    @Test
    fun `token headers alone do not grant SSO access`() {
        assertThat(
            endpointInvoker.invoke(
                path = "/prefix$PATH_REQUIRING_USER_ACCESS",
                headers = httpHeadersOf("Authorization" to "Bearer not-a-jwt"),
            ).code,
        ).isEqualTo(403)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.NO_TOKEN,
            emailMatchesHeader = EmailMatchesHeader.NO_TOKEN,
            identitySource = IdentitySource.NONE,
        )
    }

    @Test
    fun `takes the caller from a valid Okta token over the forwarded headers`() {
        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_ECHOING_CALLER",
            headers = httpHeadersOf(
                "Authorization" to "Bearer ${createToken()}",
                "X-Forwarded-Email" to HEADER_EMAIL,
                "X-Forwarded-User" to HEADER_USER,
            ),
        )

        assertThat(response.body.string()).isEqualTo(TOKEN_USER)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
            identitySource = IdentitySource.TOKEN,
        )
    }

    @Test
    fun `takes the caller from the forwarded headers when token identity is switched off`() {
        settingsMutator.writeSingleValue(SSO_IDENTITY_FROM_OKTA_TOKEN, false)

        val response = endpointInvoker.invoke(
            path = "/prefix$PATH_ECHOING_CALLER",
            headers = httpHeadersOf(
                "Authorization" to "Bearer ${createToken()}",
                "X-Forwarded-Email" to HEADER_EMAIL,
            ),
        )

        assertThat(response.body.string()).isEqualTo(HEADER_USER)
        assertIdentityMetric(
            audienceAccepted = AudienceAccepted.TRUE,
            emailMatchesHeader = EmailMatchesHeader.FALSE,
            identitySource = IdentitySource.HEADER_FALLBACK,
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `blocked when groups are validated and required group is not present`() {
        assertThat(
            endpointInvoker.invoke(
                path = "/prefix$PATH_REQUIRING_GROUP_ACCESS",
                headers = httpHeadersOf(
                    "X-Forwarded-User" to "123",
                    "X-Forwarded-Groups" to "different@faire.com",
                ),
            ).code,
        ).isEqualTo(403)
        assertDetailsLogged(path = PATH_REQUIRING_GROUP_ACCESS, allowed = false)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when groups are provided but not validated`() {
        assertThat(
            endpointInvoker.invoke(
                path = "/prefix$PATH_REQUIRING_USER_ACCESS_2",
                headers = httpHeadersOf(
                    "X-Forwarded-User" to "123",
                    "X-Forwarded-Groups" to "different@faire.com",
                ),
            ).code,
        ).isEqualTo(200)
        assertDetailsLogged(path = PATH_REQUIRING_USER_ACCESS_2, allowed = true)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `allowed when groups are provided and match with incoming groups`() {
        assertThat(
            endpointInvoker.invoke(
                path = "/prefix$PATH_REQUIRING_GROUP_ACCESS",
                headers = httpHeadersOf(
                    "X-Forwarded-User" to "123",
                    "X-Forwarded-Groups" to "differentGroup@faire.com,allowedGroup@faire.com",
                ),
            ).code,
        ).isEqualTo(200)
        assertDetailsLogged(path = PATH_REQUIRING_GROUP_ACCESS, allowed = true)
    }

    private fun assertDetailsLogged(path: String, allowed: Boolean) {
        val metadata = if (allowed) {
            TestInfoAppender.takeEntries()
                .single { it.message.contains("Path: $path") }.metadata
        } else {
            TestWarningAppender.takeEntries()
                .single { it.message.contains("User did not meet required group membership") }.metadata
        }
        with(metadata) {
            assertThat(this.getOrDefault("session.authz.performed_by", "")).isEqualTo("SsoUserAccess")
            assertThat(this.getOrDefault("session.authz.allowed", "")).isEqualTo(allowed.toString())
        }
    }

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
            .issuer(configVars.getString(BackendConfigKey.OKTA_OAUTH_ISSUER))
            .audience(OKTA_CLIENT_ID)
            .subject("00u-sso-user-auth-test")
            .claim("email", TOKEN_EMAIL)
            .issueTime(now.minusMinutes(1).toDate())
            .expirationTime(now.plusHours(1).toDate())
            .build()
        val signedToken = SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.keyID).build(),
            claims,
        )
        signedToken.sign(RSASSASigner(SIGNING_KEY))
        return signedToken.serialize()
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(SsoAuthModule())
            install(TestMiskCoreModule())
            install(WebActionModule.createWithPrefix<TestAction>("/prefix/"))
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor(
            private val caller: ActionScoped<MiskCaller?>,
        ) : WebAction {
            private val logger = Logger.getLogger(ProductArea.AUTH)

            @Get(PATH_REQUIRING_GROUP_ACCESS)
            @SsoUserAccess(dontValidateGroups = false, allowedGroups = ["allowedGroup@faire.com"])
            fun groupAccess(): String {
                logger.info("Path: $PATH_REQUIRING_GROUP_ACCESS")
                return "foo"
            }

            @Get(PATH_REQUIRING_USER_ACCESS)
            @SsoUserAccess(dontValidateGroups = true)
            fun userAccess(): String {
                logger.info("Path: $PATH_REQUIRING_USER_ACCESS")
                return "bar"
            }

            @Get(PATH_REQUIRING_USER_ACCESS_2)
            @SsoUserAccess(dontValidateGroups = true, allowedGroups = ["allowedGroup@faire.com"])
            fun userAccess2(): String {
                logger.info("Path: $PATH_REQUIRING_USER_ACCESS_2")
                return "it"
            }

            @Get(PATH_ECHOING_CALLER)
            @SsoUserAccess(dontValidateGroups = true)
            fun callerUser(): String = caller.get()!!.user!!
        }
    }
}

private const val PATH_REQUIRING_GROUP_ACCESS = "/auth/group-access"
private const val PATH_REQUIRING_USER_ACCESS = "/auth/user-access"
private const val PATH_REQUIRING_USER_ACCESS_2 = "/auth/user-access-2"
private const val PATH_ECHOING_CALLER = "/auth/caller"
