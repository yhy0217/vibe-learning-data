package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.writemode.WriteMode

internal class ImpersonationContextHolder {
    var value: ImpersonationContext? = null
}

internal class ImpersonationContext private constructor(
    val sid: String,
    val jti: String,
    val writeMode: WriteMode,
    val brandToken: Token<BRAND>,
    val actor: Token<USER>,
    val posLinkId: String?,
) {
    companion object {
        fun fromVerified(claims: ImpersonationClaims): ImpersonationContext {
            return ImpersonationContext(
                sid = claims.sid,
                jti = claims.jti,
                writeMode = claims.writeMode,
                brandToken = claims.dest.toToken<BRAND>(),
                actor = claims.sub.toToken<USER>(),
                posLinkId = claims.posLinkId,
            )
        }
    }

    override fun toString(): String {
        return "ImpersonationContext(" +
            "sid=$sid, " +
            "jti=$jti, " +
            "writeMode=$writeMode, " +
            "brandToken=$brandToken, " +
            "actor=$actor, " +
            "posLinkId=$posLinkId" +
            ")"
    }
}
