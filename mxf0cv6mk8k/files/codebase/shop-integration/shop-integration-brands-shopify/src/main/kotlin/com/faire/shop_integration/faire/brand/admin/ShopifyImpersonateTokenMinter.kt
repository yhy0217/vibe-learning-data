package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.ConfigVars
import com.faire.core.time.Clock
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationSigningKeys
import com.faire.writemode.WriteMode
import io.jsonwebtoken.Jwts
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Date

@Singleton
internal class ShopifyImpersonateTokenMinter @Inject constructor(
    private val signingKeys: ImpersonationSigningKeys,
    private val configVars: ConfigVars,
    private val clock: Clock,
) {
    fun mint(
        brandToken: Token<BRAND>,
        actorToken: Token<USER>,
        sid: String,
        jti: String,
        writeMode: WriteMode,
        posLinkId: String,
    ): MintedToken {
        val claims = ImpersonationClaims.create(
            dest = brandToken.id,
            sub = actorToken.id,
            aud = configVars.getString(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY),
            sid = sid,
            jti = jti,
            issuedAt = Date(clock.currentTimeMillis()),
            writeMode = writeMode,
            posLinkId = posLinkId,
        )
        val compactToken = Jwts.builder()
            .claims()
            .add(claims.toPayload())
            .and()
            .signWith(signingKeys.current, signingKeys.algorithm)
            .compact()

        return MintedToken(token = compactToken, expiresAtMillis = claims.exp.time)
    }

    data class MintedToken(
        val token: String,
        val expiresAtMillis: Long,
    )
}
