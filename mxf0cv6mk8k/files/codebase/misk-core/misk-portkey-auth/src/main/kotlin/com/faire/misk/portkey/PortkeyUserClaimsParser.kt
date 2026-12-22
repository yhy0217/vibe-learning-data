package com.faire.misk.portkey

import com.faire.common.fromJsonSafe
import com.faire.core.email.EmailAddress
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class PortkeyParsedClaims(
    val email: EmailAddress,
)

@Singleton
internal class PortkeyUserClaimsParser @Inject constructor(
    private val gson: Gson,
) {
    internal constructor() : this(Gson())

    fun parseClaims(claimsJson: String?): PortkeyParsedClaims? {
        if (claimsJson == null) return null
        val claims = gson.fromJsonSafe<PortkeyUserClaims>(claimsJson) ?: return null
        val email = EmailAddress.parseFaireEmployeeEmailAddress(claims.email) ?: return null
        return PortkeyParsedClaims(email = email)
    }

    private data class PortkeyUserClaims(
        val email: String? = null,
    )
}
