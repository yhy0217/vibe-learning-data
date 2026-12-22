package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.google.gson.Gson
import io.jsonwebtoken.Jwts
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import javax.crypto.SecretKey

private const val CURRENT_KEY = "current-impersonation-signing-key-32b"
private const val PREVIOUS_KEY = "previous-impersonation-signing-key-32"

// Terraform provisions 64-character key material, which is long enough that jjwt would infer
// HS512 from the key length alone.
private const val SIXTY_FOUR_BYTE_KEY = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ImpersonationSigningKeysTest {
    private val gson = Gson()
    private val secretConfigVars = FakeSecretConfigVars()

    @Test
    fun `token signed with previous key verifies when both keys are configured`() {
        overrideSigningKeySecret("[\"$CURRENT_KEY\", \"$PREVIOUS_KEY\"]")
        val signingKeys = ImpersonationSigningKeys(secretConfigVars, gson)

        val token = signToken(signingKeys.verificationKeys.last())

        assertThat(verifyWithAnyKey(token, signingKeys.verificationKeys)).isTrue()
    }

    @Test
    fun `throws when signing key secret is absent`() {
        // The enum's testValue is a real dev/test placeholder (needed so full-graph boot tests
        // succeed without a provisioned secret), so simulate "absent" explicitly rather than
        // relying on FakeSecretConfigVars falling back to testValue.
        overrideSigningKeySecret("")

        assertThatThrownBy {
            ImpersonationSigningKeys(secretConfigVars, gson)
        }.isInstanceOf<IllegalStateException>()
            .hasMessage("SHOPIFY_IMPERSONATION_SIGNING_KEY must contain at least one non-empty signing key")
    }

    @Test
    fun `throws rather than promoting the previous key when the current entry is blank`() {
        overrideSigningKeySecret("[\"\", \"$PREVIOUS_KEY\"]")

        assertThatThrownBy {
            ImpersonationSigningKeys(secretConfigVars, gson)
        }.isInstanceOf<IllegalStateException>()
            .hasMessage("SHOPIFY_IMPERSONATION_SIGNING_KEY entry 0 must be at least 32 bytes for HS256")
    }

    @Test
    fun `throws a configuration error rather than an NPE when a configured key is null`() {
        overrideSigningKeySecret("[\"$CURRENT_KEY\", null]")

        assertThatThrownBy {
            ImpersonationSigningKeys(secretConfigVars, gson)
        }.isInstanceOf<IllegalStateException>()
            .hasMessage("SHOPIFY_IMPERSONATION_SIGNING_KEY entry 1 must be at least 32 bytes for HS256")
    }

    @Test
    fun `throws when a configured key is too short for HS256`() {
        overrideSigningKeySecret("[\"$CURRENT_KEY\", \"too-short\"]")

        assertThatThrownBy {
            ImpersonationSigningKeys(secretConfigVars, gson)
        }.isInstanceOf<IllegalStateException>()
            .hasMessage("SHOPIFY_IMPERSONATION_SIGNING_KEY entry 1 must be at least 32 bytes for HS256")
    }

    @Test
    fun `signs with HS256 even when the configured key is long enough to imply HS512`() {
        overrideSigningKeySecret("[\"$SIXTY_FOUR_BYTE_KEY\"]")
        val signingKeys = ImpersonationSigningKeys(secretConfigVars, gson)

        val token = Jwts.builder()
            .subject("test-subject")
            .signWith(signingKeys.current, signingKeys.algorithm)
            .compact()

        val header = Jwts.parser()
            .verifyWith(signingKeys.current)
            .build()
            .parseSignedClaims(token)
            .header
        assertThat(header.algorithm).isEqualTo("HS256")
    }

    @Test
    fun `token signed with unrelated secret fails verification when only current key is configured`() {
        overrideSigningKeySecret("[\"$CURRENT_KEY\"]")
        val signingKeys = ImpersonationSigningKeys(secretConfigVars, gson)

        val unrelatedSigningKey = Jwts.SIG.HS256.key().build()
        val token = signToken(unrelatedSigningKey)

        assertThat(verifyWithAnyKey(token, signingKeys.verificationKeys)).isFalse()
    }

    private fun overrideSigningKeySecret(value: String) {
        secretConfigVars.overrideSecret(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
            value,
        )
    }

    private fun signToken(signingKey: SecretKey): String {
        return Jwts.builder()
            .subject("test-subject")
            .signWith(signingKey, Jwts.SIG.HS256)
            .compact()
    }

    private fun verifyWithAnyKey(jwt: String, verificationKeys: List<SecretKey>): Boolean {
        return verificationKeys.any { verificationKey ->
            try {
                Jwts.parser()
                    .verifyWith(verificationKey)
                    .build()
                    .parseSignedClaims(jwt)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
