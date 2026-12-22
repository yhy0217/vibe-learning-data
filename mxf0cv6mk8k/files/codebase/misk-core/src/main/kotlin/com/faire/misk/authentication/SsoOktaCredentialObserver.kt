package com.faire.misk.authentication

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.getParsed
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.metrics.SsoOktaCredentialMetric
import com.faire.misk.authentication.metrics.SsoOktaCredentialMetric.Labels
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.AudienceAccepted
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.EmailMatchesHeader
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.Headers

private const val AUTHORIZATION_HEADER = "Authorization"
private const val OBSERVATION_LOG_MESSAGE = "Observed Okta credentials in SSO authenticator"
private const val AUTHORIZATION_OUTCOME_METADATA = "authorizationOutcome"
private const val REASON_METADATA = "reason"
private const val EXPIRY_BUCKET_METADATA = "expiryBucket"
private const val ISSUER_METADATA = "issuer"
private const val AUDIENCE_METADATA = "audience"
private const val AUTHORIZATION_SCHEME_METADATA = "authorizationScheme"
private const val EMAIL_CLAIM = "email"
private const val ACCEPTED_CLIENT_IDS_FAILURE_LOG_KEY = "sso-okta-accepted-client-ids-failure"

private val LOGGED_OUTCOMES = setOf(
    SsoOktaCredentialOutcome.FAILED_VALIDATION,
    SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
    SsoOktaCredentialOutcome.UNEXPECTED_ISSUER,
)

private val logger = Logger.getLogger(ProductArea.AUTH)
private val slowLogger = SlowLogger(logger)

@Singleton
internal class SsoOktaCredentialObserver @Inject constructor(
    private val oktaTokenValidator: OktaTokenValidator,
    private val configVars: ConfigVars,
) {
    fun observe(requestHeaders: Headers): SsoOktaIdentityObservation {
        val observation = classifyAuthorization(requestHeaders[AUTHORIZATION_HEADER])
        recordMetric(observation)
        if (observation.outcome in LOGGED_OUTCOMES) {
            logObservation(observation)
        }

        return observation.validatedClaims?.let { observeIdentity(it, requestHeaders) }
            ?: SsoOktaIdentityObservation.NO_TOKEN
    }

    private fun observeIdentity(validatedClaims: JWTClaimsSet, requestHeaders: Headers): SsoOktaIdentityObservation {
        val audienceAccepted = audienceAccepted(validatedClaims)
        val tokenUser = (validatedClaims.getClaim(EMAIL_CLAIM) as? String)
            ?.substringBefore("@")
            ?.takeIf { it.isNotBlank() }
        return SsoOktaIdentityObservation(
            trustedTokenUser = tokenUser.takeIf { audienceAccepted == AudienceAccepted.TRUE },
            audienceAccepted = audienceAccepted,
            emailMatchesHeader = emailMatchesHeader(tokenUser, requestHeaders[SsoUserAuthenticator.EMAIL_HEADER]),
        )
    }

    private fun audienceAccepted(validatedClaims: JWTClaimsSet): AudienceAccepted {
        return try {
            val acceptedClientIds = configVars
                .getParsed<BackendConfigKey, List<String>>(BackendConfigKey.OKTA_SSO_ACCEPTED_CLIENT_IDS)
            when {
                acceptedClientIds.isEmpty() -> AudienceAccepted.NO_CONFIG
                validatedClaims.audience.all { it in acceptedClientIds } -> AudienceAccepted.TRUE
                else -> AudienceAccepted.FALSE
            }
        } catch (exception: Exception) {
            slowLogger.warn(ACCEPTED_CLIENT_IDS_FAILURE_LOG_KEY, exception) {
                "Failed to read accepted Okta client IDs in SSO authenticator"
            }
            AudienceAccepted.NO_CONFIG
        }
    }

    private fun emailMatchesHeader(tokenUser: String?, headerEmail: String?): EmailMatchesHeader {
        if (headerEmail.isNullOrBlank()) {
            return EmailMatchesHeader.NO_HEADER
        }

        return if (tokenUser == headerEmail.substringBefore("@")) {
            EmailMatchesHeader.TRUE
        } else {
            EmailMatchesHeader.FALSE
        }
    }

    private fun classifyAuthorization(authorizationHeader: String?): AuthorizationObservation {
        if (authorizationHeader == null) {
            return AuthorizationObservation(outcome = SsoOktaCredentialOutcome.HEADER_ABSENT)
        }

        val authorizationScheme = SsoOktaAuthorizationScheme.fromAuthorizationHeader(authorizationHeader)
        val bearerToken = extractBearerToken(authorizationHeader.trim(), authorizationScheme)
            ?: return AuthorizationObservation(
                outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
                reason = SsoOktaCredentialReason.NOT_BEARER,
                authorizationScheme = authorizationScheme,
            )
        val signedToken = parseSignedToken(bearerToken)
            ?: return AuthorizationObservation(
                outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
                reason = SsoOktaCredentialReason.MALFORMED_JWT,
                authorizationScheme = authorizationScheme,
            )
        val unvalidatedClaims = parseClaims(signedToken)
            ?: return AuthorizationObservation(
                outcome = SsoOktaCredentialOutcome.NOT_PARSEABLE_AS_JWT,
                reason = SsoOktaCredentialReason.UNREADABLE_CLAIMS,
                authorizationScheme = authorizationScheme,
            )

        val issuer = unvalidatedClaims.issuer
        val audience = normalizeAudience(unvalidatedClaims)

        if (!oktaTokenValidator.hasExpectedIssuer(unvalidatedClaims)) {
            return AuthorizationObservation(
                outcome = SsoOktaCredentialOutcome.UNEXPECTED_ISSUER,
                issuer = issuer,
                audience = audience,
            )
        }

        return when (val result = oktaTokenValidator.validate(signedToken)) {
            is OktaTokenValidationResult.Valid -> {
                val validatedIssuer = result.claimsSet.issuer
                val validatedAudience = normalizeAudience(result.claimsSet)
                if (validatedIssuer == null || validatedAudience == null) {
                    AuthorizationObservation(
                        outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
                        reason = SsoOktaCredentialReason.OTHER,
                        issuer = issuer,
                        audience = audience,
                    )
                } else {
                    AuthorizationObservation(
                        outcome = SsoOktaCredentialOutcome.VALID,
                        issuer = validatedIssuer,
                        audience = validatedAudience,
                        validatedClaims = result.claimsSet,
                    )
                }
            }
            is OktaTokenValidationResult.Invalid -> AuthorizationObservation(
                outcome = SsoOktaCredentialOutcome.FAILED_VALIDATION,
                reason = result.reason,
                expiryBucket = result.expiryBucket,
                issuer = issuer,
                audience = audience,
            )
        }
    }

    private fun recordMetric(observation: AuthorizationObservation) {
        SsoOktaCredentialMetric.increment(
            Labels.OUTCOME withValue observation.outcome,
            Labels.REASON withValue observation.reason,
            Labels.EXPIRY_BUCKET withValue observation.expiryBucket,
            Labels.AUDIENCE withValue (observation.audience ?: SsoOktaCredentialMetric.NONE_AUDIENCE),
        )
    }

    private fun logObservation(observation: AuthorizationObservation) {
        logger.info(
            messageSupplier = { OBSERVATION_LOG_MESSAGE },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    buildMap {
                        put(AUTHORIZATION_OUTCOME_METADATA, observation.outcome.name.lowercase())
                        put(REASON_METADATA, observation.reason.name.lowercase())
                        if (observation.expiryBucket != SsoOktaCredentialExpiryBucket.NOT_APPLICABLE) {
                            put(EXPIRY_BUCKET_METADATA, observation.expiryBucket.name.lowercase())
                        }
                        observation.issuer?.let { put(ISSUER_METADATA, it) }
                        observation.audience?.let { put(AUDIENCE_METADATA, it) }
                        if (observation.authorizationScheme != SsoOktaAuthorizationScheme.NOT_APPLICABLE) {
                            put(AUTHORIZATION_SCHEME_METADATA, observation.authorizationScheme.name.lowercase())
                        }
                    },
                )
            },
        )
    }

    private fun extractBearerToken(
        trimmedHeader: String,
        authorizationScheme: SsoOktaAuthorizationScheme,
    ): String? {
        val schemeEnd = trimmedHeader.indexOfFirst { it.isWhitespace() }
        if (authorizationScheme != SsoOktaAuthorizationScheme.BEARER || schemeEnd <= 0) {
            return null
        }

        return trimmedHeader.substring(schemeEnd).trim().takeIf { it.isNotEmpty() }
    }

    private fun parseSignedToken(bearerToken: String): SignedJWT? =
        try {
            SignedJWT.parse(bearerToken)
        } catch (_: Exception) {
            null
        }

    private fun parseClaims(signedToken: SignedJWT): JWTClaimsSet? =
        try {
            signedToken.jwtClaimsSet
        } catch (_: Exception) {
            null
        }

    private fun normalizeAudience(claimsSet: JWTClaimsSet): String? =
        claimsSet.audience
            ?.asSequence()
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.sorted()
            ?.joinToString(",")
            ?.takeIf { it.isNotEmpty() }

    private data class AuthorizationObservation(
        val outcome: SsoOktaCredentialOutcome,
        val reason: SsoOktaCredentialReason = SsoOktaCredentialReason.NOT_APPLICABLE,
        val expiryBucket: SsoOktaCredentialExpiryBucket = SsoOktaCredentialExpiryBucket.NOT_APPLICABLE,
        val issuer: String? = null,
        val audience: String? = null,
        val authorizationScheme: SsoOktaAuthorizationScheme = SsoOktaAuthorizationScheme.NOT_APPLICABLE,
        val validatedClaims: JWTClaimsSet? = null,
    )
}
