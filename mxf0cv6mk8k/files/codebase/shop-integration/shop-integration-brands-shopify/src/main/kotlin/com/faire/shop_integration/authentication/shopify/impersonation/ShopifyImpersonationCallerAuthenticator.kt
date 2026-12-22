package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.exceptions.UnauthenticatedException
import misk.scope.ActionScoped
import misk.security.authz.MiskCallerAuthenticator
import misk.web.HttpCall

@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationCallerAuthenticator @Inject internal constructor(
    private val httpCall: ActionScoped<HttpCall>,
    private val tokenVerifier: ShopifyImpersonationTokenVerifier,
    private val impersonationContextHolder: ActionScopedOptional<ImpersonationContextHolder>,
) : MiskCallerAuthenticator {
    override fun getAuthenticatedCaller(): MiskCaller? {
        val token = ImpersonationBearerToken.readBearerToken(httpCall.get()) ?: return null
        val claims = try {
            tokenVerifier.validate(token)
        } catch (_: UnauthenticatedException) {
            return null
        }
        val context = ImpersonationContext.fromVerified(claims)
        val holder = impersonationContextHolder.getIfInScope() ?: return null
        holder.value = context
        ShopifyImpersonationLogContext.stampImpersonationLogContext(context)
        return MiskCaller(service = SHOPIFY_SALES_CHANNEL_APP.appName)
    }
}
