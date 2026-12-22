package com.faire.shop_integration.faire.brand.admin

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal class BrandAdminModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdminGetBrandPosProductsAction>())
        install(WebActionModule.create<AdminGetBrandPosProductDetailsAction>())
        install(WebActionModule.create<AdminGetShopifyProductDiagnosticsAction>())
        install(WebActionModule.create<AdminGetFaireOptionDiagnosticsAction>())
        install(WebActionModule.create<AdminGetFaireProductDiagnosticsAction>())
        install(WebActionModule.create<AdminGetShopifyVariantDiagnosticsAction>())
        install(WebActionModule.create<AdminResyncPosProductImagesAction>())
        install(WebActionModule.create<AdminResetShopifyBrandOnboardingAction>())

        bind<ShopifyImpersonateStoresResolver>().to<RealShopifyImpersonateStoresResolver>()
        bind<ShopifyImpersonateTokenRateLimiter>().to<RealShopifyImpersonateTokenRateLimiter>()
        bind<ShopifyImpersonationSurveyDeduplicator>().to<RedisShopifyImpersonationSurveyDeduplicator>()
    }
}
