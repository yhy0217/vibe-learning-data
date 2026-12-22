package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.ShopifySalesChannelBannerType.PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.ShopifyBannerDismissalQueries
import com.faire.shop_integration.link.brand.preorder_sync.BrandLinkPreorderSyncSettingQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncAnnouncementBannerVisibilityChecker @Inject constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val settings: Settings,
) {
    fun shouldShowBanner(): Boolean {
        if (!settings.get(linkScoping.faireBrandToken, ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117)) {
            return false
        }

        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(linkScoping.brandLinkId)
            val dbDismissal = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = dbBrandLink.id,
                bannerType = PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL,
            )
            dbDismissal?.dismissedAt == null &&
                dbBrandLink.isActive() &&
                dbBrandLink.pos_link.posType == SHOPIFY &&
                BrandLinkPreorderSyncSettingQueries.singleOrNullByBrandLinkId(session, dbBrandLink.id) == null
        }
    }
}
