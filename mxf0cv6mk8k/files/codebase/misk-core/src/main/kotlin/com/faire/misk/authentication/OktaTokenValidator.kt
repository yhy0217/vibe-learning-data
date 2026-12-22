package com.faire.misk.authentication

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.time.Clock
import com.nimbusds.jose.JOSEException
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.jwk.source.JWKSource
import com.nimbusds.jose.jwk.source.RemoteJWKSet
import com.nimbusds.jose.proc.BadJOSEException
import com.nimbusds.jose.proc.JWSVerificationKeySelector
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jose.proc.SimpleSecurityContext
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.nimbusds.jwt.proc.DefaultJWTProcessor
import com.nimbusds.jwt.proc.JWTProcessor
import com.nimbusds.jwt.util.DateUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.net.URL
import java.util.Date

private const val MAX_CLOCK_SKEW_SECONDS = 300L

@Singleton
internal class OktaTokenValidator @Inject constructor(
    private val clock: Clock,
    configVars: ConfigVars,
) {
    @VisibleForTesting
    var publicKeySource: JWKSource<SecurityContext> = RemoteJWKSet(
        URL(configVars.getString(BackendConfigKey.OKTA_OAUTH_KEYS_URL)),
    )

    private val issuer = configVars.getString(BackendConfigKey.OKTA_OAUTH_ISSUER)

    private val tokenProcessor: JWTProcessor<SecurityContext> by lazy {
        val processor = DefaultJWTProcessor<SecurityContext>()
        processor.setJWSKeySelector(JWSVerificationKeySelector(JWSAlgorithm.RS256, publicKeySource))
        processor.setJWTClaimsSetVerifier { claimsSet, _ -> validateClaimsSet(claimsSet) }
        processor
    }

    fun hasExpectedIssuer(claimsSet: JWTClaimsSet): Boolean = claimsSet.issuer == issuer

    fun validate(serializedToken: String): OktaTokenValidationResult =
        processToken { tokenProcessor.process(serializedToken, SimpleSecurityContext()) }

    fun validate(signedToken: SignedJWT): OktaTokenValidationResult =
        processToken { tokenProcessor.process(signedToken, SimpleSecurityContext()) }

    private fun processToken(process: () -> JWTClaimsSet): OktaTokenValidationResult {
        return try {
            OktaTokenValidationResult.Valid(process())
        } catch (exception: OktaClaimsRejectedException) {
            OktaTokenValidationResult.Invalid(
                reason = exception.reason,
                expiryBucket = expiryBucket(exception),
            )
        } catch (_: BadJOSEException) {
            OktaTokenValidationResult.Invalid(SsoOktaCredentialReason.INVALID_SIGNATURE)
        } catch (_: JOSEException) {
            OktaTokenValidationResult.Invalid(SsoOktaCredentialReason.OTHER)
        } catch (_: Exception) {
            OktaTokenValidationResult.Invalid(SsoOktaCredentialReason.OTHER)
        }
    }

    private fun expiryBucket(exception: OktaClaimsRejectedException): SsoOktaCredentialExpiryBucket {
        val expirationTime = exception.expirationTime
        if (exception.reason != SsoOktaCredentialReason.EXPIRED || expirationTime == null) {
            return SsoOktaCredentialExpiryBucket.NOT_APPLICABLE
        }

        return SsoOktaCredentialExpiryBucket.fromExpiredByMillis(
            clock.currentDateTime().toDate().time - expirationTime.time,
        )
    }

    private fun validateClaimsSet(claimsSet: JWTClaimsSet) {
        val now = clock.currentDateTime().toDate()
        val reason = claimRejectionReason(claimsSet, now) ?: return
        throw OktaClaimsRejectedException(
            reason = reason,
            expirationTime = claimsSet.expirationTime,
        )
    }

    private fun claimRejectionReason(claimsSet: JWTClaimsSet, now: Date): SsoOktaCredentialReason? {
        return when {
            claimsSet.expirationTime == null -> SsoOktaCredentialReason.NO_EXPIRATION
            !DateUtils.isAfter(claimsSet.expirationTime, now, MAX_CLOCK_SKEW_SECONDS) ->
                SsoOktaCredentialReason.EXPIRED
            claimsSet.issueTime == null -> SsoOktaCredentialReason.NO_ISSUED_TIME
            !DateUtils.isBefore(claimsSet.issueTime, now, MAX_CLOCK_SKEW_SECONDS) ->
                SsoOktaCredentialReason.INVALID_ISSUED_TIME
            claimsSet.notBeforeTime != null &&
                !DateUtils.isBefore(claimsSet.notBeforeTime, now, MAX_CLOCK_SKEW_SECONDS) ->
                SsoOktaCredentialReason.NOT_YET_VALID
            !hasExpectedIssuer(claimsSet) -> SsoOktaCredentialReason.INVALID_ISSUER
            claimsSet.audience.isNullOrEmpty() || claimsSet.audience.none { it.isNotBlank() } ->
                SsoOktaCredentialReason.NO_AUDIENCE
            claimsSet.subject == null -> SsoOktaCredentialReason.INVALID_SUBJECT
            else -> null
        }
    }
}
