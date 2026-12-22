package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.FakeConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.time.TestClock
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.faire.settings.FakeSettings
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.writemode.WriteMode
import com.google.gson.Gson
import io.jsonwebtoken.Jwts
import misk.exceptions.UnauthenticatedException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date
import javax.crypto.SecretKey

private const val CURRENT_KEY = "current-impersonation-signing-key-32b"
private const val ISSUED_AT_MILLIS = 1_700_000_000_000L
private const val AUDIENCE = "shopify-app-client-id"
private const val OTHER_AUDIENCE = "other-app-client-id"
private const val SESSION_ID = "session-id"
private const val JWT_ID = "jwt-id"
private const val MALFORMED_TOKEN = "not-a-jwt"

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationTokenVerifierTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))
    private val clock = TestClock()
    private val secretConfigVars = FakeSecretConfigVars()
    private val configVars = FakeConfigVars()
    private lateinit var signingKeys: ImpersonationSigningKeys
    private lateinit var verifier: ShopifyImpersonationTokenVerifier
    private lateinit var dest: String
    private lateinit var sub: String

    @BeforeEach
    fun setUp() {
        dest = Token.generate<BRAND>().id
        sub = Token.generate<USER>().id
        secretConfigVars.overrideSecret(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
            "[\"$CURRENT_KEY\"]",
        )
        signingKeys = ImpersonationSigningKeys(secretConfigVars, Gson())
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, true)
        configVars.overrideConfigValue(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY, AUDIENCE)
        clock.setNow((ISSUED_AT_MILLIS + 30_000L).toDateTime())
        verifier = ShopifyImpersonationTokenVerifier(
            settings = settings,
            signingKeys = signingKeys,
            clock = clock,
            configVars = configVars,
        )
    }

    @Test
    fun `validate returns populated claims for a current-key token with 30 seconds left`() {
        val original = validClaims()
        val token = sign(original)

        val verified = verifier.validate(token)

        with(verified) {
            assertThat(dest).isEqualTo(original.dest)
            assertThat(sub).isEqualTo(original.sub)
            assertThat(aud).isEqualTo(original.aud)
            assertThat(sid).isEqualTo(original.sid)
            assertThat(jti).isEqualTo(original.jti)
            assertThat(iat).isEqualTo(original.iat)
            assertThat(exp).isEqualTo(original.exp)
            assertThat(writeMode).isEqualTo(original.writeMode)
        }
    }

    @Test
    fun `validate rejects a token whose exp lapsed 1 second ago`() {
        val token = sign(validClaims())
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Impersonation token has expired")
    }

    @Test
    fun `validate rejects when the kill-switch is off before checking the signature`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)
        val validToken = sign(validClaims())

        assertThatThrownBy { verifier.validate(validToken) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Shopify impersonation is disabled")

        assertThatThrownBy { verifier.validate(MALFORMED_TOKEN) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Shopify impersonation is disabled")
    }

    @Test
    fun `validate rejects a validly signed token with the wrong issuer`() {
        val token = signPayload(
            validClaims().toPayload().toMutableMap().apply {
                put(ImpersonationClaims.ISS_CLAIM, "https://attacker.example.com")
            },
        )

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Invalid impersonation token issuer")
    }

    @Test
    fun `validate rejects a signed token whose dest claim is the wrong JSON type`() {
        val token = signPayload(
            validClaims().toPayload().toMutableMap().apply {
                put(ImpersonationClaims.DEST_CLAIM, 1L)
            },
        )

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Failed to validate impersonation token")
    }

    @Test
    fun `validate rejects a validly signed token with the wrong audience`() {
        val token = sign(validClaims().copy(aud = OTHER_AUDIENCE))

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Invalid impersonation token audience")
    }

    @Test
    fun `validate rejects a token signed with an unrelated key`() {
        val unrelatedKey = Jwts.SIG.HS256.key().build()
        val token = sign(validClaims(), unrelatedKey)

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
    }

    @Test
    fun `validate rejects a signed token whose nbf is still in the future`() {
        val token = signPayload(
            validClaims().toPayload().toMutableMap().apply {
                put("nbf", Date(ISSUED_AT_MILLIS + 40_000L))
            },
        )

        assertThatThrownBy { verifier.validate(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Failed to validate impersonation token")
    }

    @Test
    fun `validateIgnoringExpiration returns claims for a token whose exp lapsed`() {
        val original = validClaims()
        val token = sign(original)
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        val verified = verifier.validateIgnoringExpiration(token)

        with(verified) {
            assertThat(dest).isEqualTo(original.dest)
            assertThat(sub).isEqualTo(original.sub)
            assertThat(sid).isEqualTo(original.sid)
            assertThat(jti).isEqualTo(original.jti)
            assertThat(writeMode).isEqualTo(original.writeMode)
        }
    }

    @Test
    fun `validateIgnoringExpiration rejects a token signed with an unrelated key`() {
        val unrelatedKey = Jwts.SIG.HS256.key().build()
        val token = sign(validClaims(), unrelatedKey)

        assertThatThrownBy { verifier.validateIgnoringExpiration(token) }
            .isInstanceOf<UnauthenticatedException>()
    }

    @Test
    fun `validateIgnoringExpiration exempts only exp, still rejecting a wrong audience`() {
        val token = sign(validClaims().copy(aud = OTHER_AUDIENCE))
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        assertThatThrownBy { verifier.validateIgnoringExpiration(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Invalid impersonation token audience")
    }

    @Test
    fun `validateIgnoringExpiration rejects an expired token whose nbf is still in the future`() {
        val token = signPayload(
            validClaims().toPayload().toMutableMap().apply {
                put("nbf", Date(ISSUED_AT_MILLIS + 120_000L))
            },
        )
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        assertThatThrownBy { verifier.validateIgnoringExpiration(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Failed to validate impersonation token")
    }

    @Test
    fun `validateIgnoringExpiration rejects when the kill-switch is off`() {
        val token = sign(validClaims())
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)

        assertThatThrownBy { verifier.validateIgnoringExpiration(token) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage("Shopify impersonation is disabled")
    }

    private fun validClaims(): ImpersonationClaims {
        return ImpersonationClaims.create(
            dest = dest,
            sub = sub,
            aud = AUDIENCE,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = Date(ISSUED_AT_MILLIS),
            writeMode = WriteMode.WRITE_MODE_RO,
        )
    }

    private fun sign(claims: ImpersonationClaims, key: SecretKey = signingKeys.current): String {
        return signPayload(claims.toPayload(), key)
    }

    private fun signPayload(
        payload: Map<String, Any>,
        key: SecretKey = signingKeys.current,
    ): String {
        return Jwts.builder()
            .claims()
            .add(payload)
            .and()
            .signWith(key, signingKeys.algorithm)
            .compact()
    }
}
