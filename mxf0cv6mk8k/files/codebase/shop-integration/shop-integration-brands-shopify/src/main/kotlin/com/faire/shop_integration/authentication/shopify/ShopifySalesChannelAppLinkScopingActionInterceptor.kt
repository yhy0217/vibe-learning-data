package com.faire.shop_integration.authentication.shopify

import com.faire.shop_integration.authentication.ShopIntegrationSessionLoggingHelper
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import kotlin.reflect.full.findAnnotation

internal class ShopifySalesChannelAppLinkScopingActionInterceptor private constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val shopifySalesChannelAppBrandTokenProvider: ShopifySalesChannelAppBrandTokenProvider,
    private val sessionLoggingHelper: ShopIntegrationSessionLoggingHelper,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val brandToken = shopifySalesChannelAppBrandTokenProvider.get()

        return brandLinkScoping.inFaireBrandScope(brandToken, false) {
            // Add comprehensive session data to logs to match traditional session-based endpoints
            sessionLoggingHelper.addBrandSessionLoggingContext(
                brandToken = brandToken,
                brandLinkId = brandLinkScoping.brandLinkIdOrNull(),
            )

            chain.proceed(chain.args)
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val brandLinkScoping: BrandLinkScoping,
        private val shopifySalesChannelAppBrandTokenProvider: ShopifySalesChannelAppBrandTokenProvider,
        private val sessionLoggingHelper: ShopIntegrationSessionLoggingHelper,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            action.function.findAnnotation<ShopifySalesChannelAppScoping>() ?: return null

            return ShopifySalesChannelAppLinkScopingActionInterceptor(
                brandLinkScoping,
                shopifySalesChannelAppBrandTokenProvider,
                sessionLoggingHelper,
            )
        }
    }
}
