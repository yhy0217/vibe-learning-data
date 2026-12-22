package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.shop_integration.home_resource.ShopifyImpersonationStoreIdResolver
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import misk.scope.ActionScoped
import misk.web.HttpCall

private const val UNRESOLVED_DESTINATION_MESSAGE = "Impersonation token destination is not impersonable"

/**
 * Resolves the impersonated caller of a route that authenticates inline instead of through misk access control. Such
 * a route decides for itself which caller it is serving, so it verifies the presented token and reads the kill-switch
 * here rather than inheriting either decision from [ShopifyImpersonationCallerAuthenticator].
 *
 * Only [ShopifyImpersonationTokenVerifier.validate] is reachable from here: the expiry-ignoring verify belongs to the
 * mint endpoint alone, or the 60 second token lifetime would mean nothing on the data plane.
 */
@Singleton
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonatedCallerResolver @Inject internal constructor(
    private val httpCall: ActionScoped<HttpCall>,
    private val settings: Settings,
    private val tokenVerifier: ShopifyImpersonationTokenVerifier,
    private val storeIdResolver: ShopifyImpersonationStoreIdResolver,
) {
    /**
     * Returns null when the request is not an authorized impersonation request at all, leaving the caller free to fall
     * back to its own authentication. Throws [UnauthenticatedException] once a token has verified but names a
     * destination the session may not act as, because a verified impersonation token must never then be reinterpreted
     * as something else.
     */
    fun resolve(): ShopifyImpersonatedCaller? {
        val token = ImpersonationBearerToken.readBearerToken(httpCall.get()) ?: return null
        // Deliberately redundant with the verifier's own kill-switch check: this route is one of the four places the
        // switch is read, and it fails closed before any signing key is touched.
        if (!settings.get(ENABLE_SHOPIFY_IMPERSONATION)) {
            return null
        }
        val claims = try {
            tokenVerifier.validate(token)
        } catch (_: UnauthenticatedException) {
            return null
        }

        // Stamped before the destination is resolved so a denial below is attributable to the actor and session too.
        val context = ImpersonationContext.fromVerified(claims)
        ShopifyImpersonationLogContext.stampImpersonationLogContext(context)

        val shopifyStoreId = storeIdResolver.resolve(
            brandToken = context.brandToken,
            posLinkId = context.posLinkId,
        ) ?: throw UnauthenticatedException(UNRESOLVED_DESTINATION_MESSAGE)

        return ShopifyImpersonatedCaller(brandToken = context.brandToken, shopifyStoreId = shopifyStoreId)
    }
}

internal data class ShopifyImpersonatedCaller(
    val brandToken: Token<BRAND>,
    val shopifyStoreId: ShopifyStoreId,
)
