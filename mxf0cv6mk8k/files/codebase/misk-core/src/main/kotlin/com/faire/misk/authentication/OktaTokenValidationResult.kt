package com.faire.misk.authentication

import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.proc.BadJWTException
import java.util.Date

internal enum class SsoOktaCredentialOutcome {
    HEADER_ABSENT,
    NOT_PARSEABLE_AS_JWT,
    UNEXPECTED_ISSUER,
    FAILED_VALIDATION,
    VALID,
}

internal enum class SsoOktaCredentialReason {
    NOT_APPLICABLE,
    NOT_BEARER,
    MALFORMED_JWT,
    UNREADABLE_CLAIMS,
    NO_EXPIRATION,
    EXPIRED,
    NO_ISSUED_TIME,
    INVALID_ISSUED_TIME,
    NOT_YET_VALID,
    INVALID_ISSUER,
    NO_AUDIENCE,
    INVALID_SUBJECT,
    INVALID_SIGNATURE,
    OTHER,
}

internal enum class SsoOktaCredentialExpiryBucket {
    NOT_APPLICABLE,
    LESS_THAN_5M,
    BETWEEN_5M_AND_60M,
    BETWEEN_1H_AND_8H,
    MORE_THAN_8H,
    ;

    companion object {
        fun fromExpiredByMillis(expiredByMillis: Long): SsoOktaCredentialExpiryBucket {
            return when {
                expiredByMillis < FIVE_MINUTES_MILLIS -> LESS_THAN_5M
                expiredByMillis < SIXTY_MINUTES_MILLIS -> BETWEEN_5M_AND_60M
                expiredByMillis < EIGHT_HOURS_MILLIS -> BETWEEN_1H_AND_8H
                else -> MORE_THAN_8H
            }
        }

        private const val FIVE_MINUTES_MILLIS = 5L * 60L * 1000L
        private const val SIXTY_MINUTES_MILLIS = 60L * 60L * 1000L
        private const val EIGHT_HOURS_MILLIS = 8L * 60L * 60L * 1000L
    }
}

internal enum class SsoOktaAuthorizationScheme {
    NOT_APPLICABLE,
    ABSENT,
    BEARER,
    BASIC,
    OTHER,
    ;

    companion object {
        fun fromAuthorizationHeader(authorizationHeader: String?): SsoOktaAuthorizationScheme {
            val scheme = authorizationHeader?.trim()?.takeWhile { !it.isWhitespace() } ?: return ABSENT
            return when (scheme.lowercase()) {
                BEARER_SCHEME -> BEARER
                BASIC_SCHEME -> BASIC
                else -> OTHER
            }
        }

        private const val BEARER_SCHEME = "bearer"
        private const val BASIC_SCHEME = "basic"
    }
}

internal sealed class OktaTokenValidationResult {
    data class Valid(val claimsSet: JWTClaimsSet) : OktaTokenValidationResult()

    data class Invalid(
        val reason: SsoOktaCredentialReason,
        val expiryBucket: SsoOktaCredentialExpiryBucket = SsoOktaCredentialExpiryBucket.NOT_APPLICABLE,
    ) : OktaTokenValidationResult()
}

internal class OktaClaimsRejectedException(
    val reason: SsoOktaCredentialReason,
    val expirationTime: Date?,
) : BadJWTException(reason.name)
