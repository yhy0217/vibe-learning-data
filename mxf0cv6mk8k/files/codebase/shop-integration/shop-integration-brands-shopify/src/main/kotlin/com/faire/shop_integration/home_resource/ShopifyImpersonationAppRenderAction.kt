package com.faire.shop_integration.home_resource

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ExcludeFromWebApi
import com.faire.api.Subdomain
import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.Redacted
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.CRITICAL
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationContext
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.web.WebConstants.INTEGRATION_ROOT_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers

@OperationalDoc(
    purpose = """
        Renders the Sales Channel app shell for a Faire admin impersonating a brand's Shopify store. Verifies the
        signed bootstrap token, resolves the store and returns the app template with impersonation context and strict
        security headers.
    """,
    failureImpact = """
        The Faire admin sees a forbidden error and cannot open the impersonated brand view. Read-only and safe to
        retry with a freshly issued bootstrap token. No brand data is written and there is no downstream impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifyImpersonationAppRenderAction @Inject constructor(
    private val settings: Settings,
    private val tokenVerifier: ShopifyImpersonationTokenVerifier,
    private val templateBuilder: ShopifyAppHomeTemplate.Builder<ShopifySalesChannelAppHomeTemplate>,
    private val env: Env,
    private val storeIdResolver: ShopifyImpersonationStoreIdResolver,
) : WebAction {
    @Get("$INTEGRATION_ROOT_PATH/shopify/impersonate/start")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.TEXT_HTML)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @EndpointPriority(CRITICAL)
    @Unauthenticated
    @ExcludeFromWebApi
    @DoNotLogRequest
    fun handle(
        @Redacted @QueryParam("t") bootstrapToken: String?,
    ): Response<ShopifySalesChannelAppHomeTemplate> {
        if (!settings.get(ENABLE_SHOPIFY_IMPERSONATION)) {
            throw forbidden()
        }
        if (bootstrapToken.isNullOrBlank()) {
            throw forbidden()
        }

        val claims = try {
            tokenVerifier.validate(bootstrapToken)
        } catch (_: UnauthenticatedException) {
            throw forbidden()
        }

        val impersonationContext = try {
            ImpersonationContext.fromVerified(claims)
        } catch (_: IllegalArgumentException) {
            throw forbidden()
        }

        val storeId = storeIdResolver.resolve(
            brandToken = impersonationContext.brandToken,
            posLinkId = impersonationContext.posLinkId,
        ) ?: throw forbidden()
        val securityHeaderValue = FrameAncestorsHeaderBuilder.build(
            shopUrl = storeId.shopUrl,
            branch = FrameAncestorsBranch.IMPERSONATION,
            env = env,
        )

        return Response(
            body = templateBuilder.build(
                localeKey = LocaleKey.ENGLISH,
                storeId = storeId,
                impersonation = true,
                impersonationWriteMode = claims.writeMode.name,
                impersonationToken = bootstrapToken,
            ),
            headers = Headers.headersOf(
                "Cache-Control",
                "no-store, private",
                "Referrer-Policy",
                "no-referrer",
                "X-Content-Type-Options",
                "nosniff",
                "Content-Security-Policy",
                securityHeaderValue,
            ),
        )
    }
}
