package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.writemode.WriteMode
import io.jsonwebtoken.Claims
import java.util.Date

internal data class ImpersonationClaims(
    val dest: String,
    val sub: String,
    val aud: String,
    val sid: String,
    val jti: String,
    val iat: Date,
    val exp: Date,
    val writeMode: WriteMode,
    val posLinkId: String? = null,
) {
    fun toPayload(): Map<String, Any> {
        return buildMap {
            put(DEST_CLAIM, dest)
            put(SUB_CLAIM, sub)
            put(AUD_CLAIM, setOf(aud))
            put(SID_CLAIM, sid)
            put(JTI_CLAIM, jti)
            put(IAT_CLAIM, Date(iat.time))
            put(EXP_CLAIM, Date(exp.time))
            put(ISS_CLAIM, ISSUER)
            put(WRITE_MODE_CLAIM, writeMode.name)
            posLinkId?.let { put(POS_LINK_ID_CLAIM, it) }
        }
    }

    companion object {
        const val ISSUER = "faire-shopify-impersonation"

        /**
         * Lifetime of an impersonation token, matching the Shopify App Bridge session token it is derived from.
         * https://shopify.dev/docs/apps/auth/session-tokens#lifetime-of-a-session-token
         */
        const val EXPIRATION_SECONDS_LIMIT = 60L

        const val DEST_CLAIM = "dest"
        const val SUB_CLAIM = "sub"
        const val AUD_CLAIM = "aud"
        const val SID_CLAIM = "sid"
        const val JTI_CLAIM = "jti"
        const val IAT_CLAIM = "iat"
        const val EXP_CLAIM = "exp"
        const val ISS_CLAIM = "iss"
        const val WRITE_MODE_CLAIM = "write_mode"

        /**
         * Names the pos link this session is pinned to, chosen once at start. A brand may hold more than one active
         * Shopify link, and resolving brand to store at request time is the ambiguous direction, so the store travels
         * in the signed token rather than being guessed. Absent on a token minted before the claim existed.
         */
        const val POS_LINK_ID_CLAIM = "pos_link_id"

        fun create(
            dest: String,
            sub: String,
            aud: String,
            sid: String,
            jti: String,
            issuedAt: Date,
            writeMode: WriteMode,
            posLinkId: String? = null,
        ): ImpersonationClaims {
            val issuedAtCopy = Date(issuedAt.time)
            val expiration = Date(issuedAtCopy.time + EXPIRATION_SECONDS_LIMIT * 1000L)
            return ImpersonationClaims(
                dest = dest,
                sub = sub,
                aud = aud,
                sid = sid,
                jti = jti,
                iat = issuedAtCopy,
                exp = expiration,
                writeMode = writeMode,
                posLinkId = posLinkId?.takeIf { it.isNotBlank() },
            )
        }

        fun fromPayload(payload: Claims): ImpersonationClaims {
            val dest = payload.getRequiredStringClaim(DEST_CLAIM)
            val sub = payload.subject
                ?: throw ImpersonationClaimsParseException(SUB_CLAIM)
            val aud = payload.audience.firstOrNull()
                ?: payload.get(AUD_CLAIM, String::class.java)
                ?: throw ImpersonationClaimsParseException(AUD_CLAIM)
            val sid = payload.getRequiredStringClaim(SID_CLAIM)
            val jti = payload.getRequiredStringClaim(JTI_CLAIM)
            val iat = payload.issuedAt
                ?: throw ImpersonationClaimsParseException(IAT_CLAIM)
            val exp = payload.expiration
                ?: throw ImpersonationClaimsParseException(EXP_CLAIM)
            val iss = payload.issuer
                ?: throw ImpersonationClaimsParseException(ISS_CLAIM)
            if (iss != ISSUER) {
                throw ImpersonationClaimsParseException(
                    ISS_CLAIM,
                    "Invalid impersonation claim: $ISS_CLAIM",
                )
            }

            val secondsDifference = (exp.time - iat.time) / 1000
            if (secondsDifference > EXPIRATION_SECONDS_LIMIT) {
                throw ImpersonationClaimsParseException(
                    EXP_CLAIM,
                    "Impersonation token expiration is too long: $secondsDifference",
                )
            }

            val writeModeName = payload.getRequiredStringClaim(WRITE_MODE_CLAIM)
            val writeMode = try {
                WriteMode.valueOf(writeModeName)
            } catch (_: IllegalArgumentException) {
                throw ImpersonationClaimsParseException(
                    WRITE_MODE_CLAIM,
                    "Invalid impersonation claim: $WRITE_MODE_CLAIM",
                )
            }

            return ImpersonationClaims(
                dest = dest,
                sub = sub,
                aud = aud,
                sid = sid,
                jti = jti,
                iat = Date(iat.time),
                exp = Date(exp.time),
                writeMode = writeMode,
                posLinkId = payload.get(POS_LINK_ID_CLAIM, String::class.java)?.takeIf { it.isNotBlank() },
            )
        }

        private fun Claims.getRequiredStringClaim(claimName: String): String {
            return get(claimName, String::class.java)
                ?: throw ImpersonationClaimsParseException(claimName)
        }
    }
}

internal class ImpersonationClaimsParseException(
    val claimName: String,
    message: String = "Missing impersonation claim: $claimName",
) : Exception(message)
