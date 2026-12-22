package com.faire.shop_integration.authentication.shopify

import com.faire.brand.valuesegments.AudienceProfileBrandHvhpFlagProviderModule
import com.faire.brand.valuesegments.BrandHvhpFlagProviderModule
import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.authentication.LinkScopingInterceptorModule
import com.faire.shop_integration.authentication.SessionLinkScoper
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationContextHolder
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationCallerAuthenticator
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationWriteGateInterceptor
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEventRecorderModule
import com.faire.shop_integration.faire.brand.BrandSessionLinkScoper
import misk.ApplicationInterceptor
import misk.scope.ActionScopedProviderModule
import misk.security.authz.MiskCallerAuthenticator
import java.util.Optional

/**
 * Authenticates callers of the Shopify Sales Channel app, including Faire admins impersonating a brand's store.
 */
class BrandsShopifyAuthenticationModule : KAbstractModule() {
    override fun configure() {
        multibind<MiskCallerAuthenticator>().to<ShopifySalesChannelAppCallerAuthenticator>()
        multibind<MiskCallerAuthenticator>().to<ShopifyImpersonationCallerAuthenticator>()

        multibind<ApplicationInterceptor.Factory>().to<ShopifyImpersonationWriteGateInterceptor.Factory>()
        multibind<ApplicationInterceptor.Factory>().to<ShopifySalesChannelAppLinkScopingActionInterceptor.Factory>()

        install(LinkScopingInterceptorModule)
        multibind<SessionLinkScoper>().to<BrandSessionLinkScoper>()

        bind<ShopifyJwtAuthenticator>().to<RealShopifyJwtAuthenticator>()

        // ShopIntegrationSessionLoggingHelper injects BrandHvhpFlagProvider, so this service needs a binding for
        // it. The default module binds the no-op; the audience-profile module overrides it via OptionalBinder.
        install(BrandHvhpFlagProviderModule)
        install(AudienceProfileBrandHvhpFlagProviderModule)
        install(ShopifyImpersonationEventRecorderModule)
        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(typeLiteral<Optional<ImpersonationContextHolder>>()) {
                        Optional.of(ImpersonationContextHolder())
                    }
                }
            },
        )
    }
}
