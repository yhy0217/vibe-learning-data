package com.faire.misk.authentication

import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.session.SessionData
import com.faire.core.session.SessionToken
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.proto.data.UserRole
import com.faire.writemode.WriteMode
import org.joda.time.DateTime

private val INVALID_TOKEN_CHARS = Regex("[^A-Za-z0-9_-]")

/**
 * [SessionData] implementation for SSO users authenticated via an OIDC proxy (e.g. oauth2-proxy
 * fronting Okta). Provides typed tokens derived from OIDC claims so that shared service logic
 * that depends on [SessionData] works transparently in tools applications.
 */
class SsoSessionData(
    val sub: String,
    val jti: String,
    val groups: Set<String>,
    val email: String,
) : SessionData {

    override val userToken: Token<USER> = Token.of(
        "u_${sub.replace(INVALID_TOKEN_CHARS, "_")}",
        USER,
    )

    override val userSessionToken: SessionToken = SessionToken(jti)

    override val serviceAccountName: String = email

    override val isFaireWorker: Boolean = true

    override val writeMode: WriteMode = WriteMode.WRITE_MODE_RW

    override val isEmployeeImpersonating: Boolean = false

    override val isServiceAccount: Boolean = false

    override val brandToken: Token<BRAND>? = null

    override val retailerToken: Token<RETAILER>? = null

    override val impersonatorToken: Token<USER>? = null

    override val accountUserToken: Token<ACCOUNT_USER>? = null

    override val userLocaleKey: LocaleKey? = null

    override val editingAsBrandToken: Token<BRAND>? = null

    override val visitId: String? = null

    override val signupSessionToken: SessionToken? = null

    override val createdAt: DateTime? = null

    @Deprecated("Use class type instead")
    override val type: SessionData.SessionType = SessionData.SessionType.USER

    @Deprecated("Use userSessionToken instead")
    override val userSessionId: Id<*>? = null

    @Deprecated("Do no use session ids, use tokens instead")
    override val signUpSessionId: Id<*>? = null

    @Deprecated("Use userToken instead")
    override val userId: Id<*>? = null

    @Deprecated("Use impersonatorToken instead")
    override val impersonatorId: Id<*>? = null

    @Deprecated("Use retailerToken instead")
    override val retailerId: Id<*>? = null

    @Deprecated("Use brandToken instead")
    override val brandId: Id<*>? = null

    @Deprecated("Use CapabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow instead")
    override val userRoles: Set<UserRole> = setOf()
}
