package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.ConfigVars
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import io.jsonwebtoken.Claims
import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.IncorrectClaimException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.SignatureException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import java.util.Date
import javax.crypto.SecretKey

private const val HS256 = "HS256"
private const val DISABLED_MESSAGE = "Shopify impersonation is disabled"
private const val EXPIRED_MESSAGE = "Impersonation token has expired"
private const val INVALID_AUDIENCE_MESSAGE = "Invalid impersonation token audience"
private const val INVALID_ISSUER_MESSAGE = "Invalid impersonation token issuer"
private const val INVALID_TOKEN_MESSAGE = "Failed to validate impersonation token"

@Singleton
internal class ShopifyImpersonationTokenVerifier @Inject internal constructor(
    private val settings: Settings,
    private val signingKeys: ImpersonationSigningKeys,
    private val clock: Clock,
    private val configVars: ConfigVars,
) {
    fun validate(token: String): ImpersonationClaims {
        val claims = parseClaims(token)
        if (claims.exp.time <= clock.currentTimeMillis()) {
            throw UnauthenticatedException(EXPIRED_MESSAGE)
        }
        return claims
    }

    /**
     * Verifies everything [validate] does apart from expiration, for the renewal flow where the presented token has
     * usually just lapsed. Only `exp` is exempt: the kill-switch, signature, issuer, algorithm and audience are all
     * still enforced.
     */
    fun validateIgnoringExpiration(token: String): ImpersonationClaims {
        return parseClaims(token, ignoreExpiration = true)
    }

    private fun parseClaims(
        token: String,
        ignoreExpiration: Boolean = false,
    ): ImpersonationClaims {
        if (!settings.get(ENABLE_SHOPIFY_IMPERSONATION)) {
            throw UnauthenticatedException(DISABLED_MESSAGE)
        }
        val payload = parseSignedClaims(token, ignoreExpiration)
        val claims = try {
            ImpersonationClaims.fromPayload(payload)
        } catch (e: Exception) {
            throw UnauthenticatedException(INVALID_TOKEN_MESSAGE, e)
        }
        val expectedAudience = configVars.getString(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY)
        if (claims.aud != expectedAudience) {
            throw UnauthenticatedException(INVALID_AUDIENCE_MESSAGE)
        }
        return claims
    }

    private fun parseSignedClaims(
        token: String,
        ignoreExpiration: Boolean,
    ): Claims {
        var signatureFailure: Exception? = null
        for (key in signingKeys.verificationKeys) {
            try {
                return parseWithKey(token, key, ignoreExpiration)
            } catch (e: SignatureException) {
                signatureFailure = e
            } catch (e: IncorrectClaimException) {
                throw UnauthenticatedException(INVALID_ISSUER_MESSAGE, e)
            } catch (e: UnauthenticatedException) {
                throw e
            } catch (e: Exception) {
                throw UnauthenticatedException(INVALID_TOKEN_MESSAGE, e)
            }
        }
        throw UnauthenticatedException(INVALID_TOKEN_MESSAGE, signatureFailure)
    }

    private fun parseWithKey(
        token: String,
        key: SecretKey,
        ignoreExpiration: Boolean,
    ): Claims {
        try {
            // Careful: jjwt validates `exp` before `nbf` and before any `require*` claim, so nothing declared here
            // runs when the token is expired. `iss` is only safe because [ImpersonationClaims.fromPayload] re-checks
            // it; any new `require*` needs an equivalent check for the ignoreExpiration path below.
            val jwt = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ImpersonationClaims.ISSUER)
                .clock { Date(clock.currentTimeMillis()) }
                .build()
                .parseSignedClaims(token)
            requireHs256(jwt.header.algorithm)
            return jwt.payload
        } catch (e: ExpiredJwtException) {
            if (ignoreExpiration) {
                requireHs256(e.header.algorithm)
                requireNotBefore(e.claims)
                return e.claims
            }
            throw UnauthenticatedException(EXPIRED_MESSAGE, e)
        }
    }

    /**
     * jjwt checks `exp` before `nbf`, so swallowing [ExpiredJwtException] skips its `nbf` check. `iss` is re-checked
     * in [ImpersonationClaims.fromPayload], but `nbf` is only enforced here.
     */
    private fun requireNotBefore(claims: Claims) {
        val notBefore = claims.notBefore ?: return
        if (clock.currentTimeMillis() < notBefore.time) {
            throw UnauthenticatedException(INVALID_TOKEN_MESSAGE)
        }
    }

    private fun requireHs256(algorithm: String?) {
        if (algorithm != HS256) {
            throw UnauthenticatedException(INVALID_TOKEN_MESSAGE)
        }
    }
}
