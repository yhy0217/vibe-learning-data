package com.faire.shop_integration.shopify_sales_channel

import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.brand.widget.ConfigurableWidgetStatus.SHOPIFY_INSTALL_PENDING
import com.faire.settings.Settings
import com.faire.settings.ShopifySalesChannelSetting.ENABLE_SHOPIFY_WHOLESALE_STOREFRONT_ONBOARDING_261210
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.BrandWidgetClient
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_WIDGET)

/**
 * Decides whether the Shopify app opens the Wholesale Storefront page after sync: only for brands still in
 * first-time app onboarding that can use the configurator and are waiting on the Shopify install. Returns false if
 * the widget info call fails.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class WholesaleStorefrontAutoOpenResolver @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val brandWidgetClient: BrandWidgetClient,
) {
    fun shouldAutoOpenWholesaleStorefront(brandToken: Token<BRAND>, brandLinkId: Id<DbBrandLink>?): Boolean {
        if (!settings.get(brandToken, ENABLE_SHOPIFY_WHOLESALE_STOREFRONT_ONBOARDING_261210) || brandLinkId == null) {
            return false
        }

        val onboardingStage = transactor.callReplicaReadOnly { session ->
            session.load(brandLinkId).integrationOnboardingStage
        }
        if (onboardingStage == PREFERENCES_SAVED) {
            return false
        }

        val widgetInfo = runCatching { brandWidgetClient.getBrandWidgetInfo(brandToken) }.getOrElse { failure ->
            if (failure !is NotFoundException) {
                logger.warn(failure, "Failed to fetch brand widget info [brandToken=$brandToken]")
            }
            return false
        }
        return widgetInfo.widgetStatus == SHOPIFY_INSTALL_PENDING
    }
}
