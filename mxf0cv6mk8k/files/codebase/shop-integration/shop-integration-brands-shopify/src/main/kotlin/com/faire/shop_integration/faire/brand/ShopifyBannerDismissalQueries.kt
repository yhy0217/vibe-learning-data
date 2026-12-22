package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.link.brand.DbBrandLink

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal object ShopifyBannerDismissalQueries {
    fun findByBrandLinkToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbShopifyBannerDismissal> {
        return session.createYawnCriteria(DbShopifyBannerDismissalTable) { dismissals ->
            addEq(dismissals.brandLink, brandLinkId)
            addIsNull(dismissals.dismissedAt)
        }.list()
    }

    fun findByBrandLinkIdAndBannerType(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        bannerType: ShopifySalesChannelBannerType,
    ): DbShopifyBannerDismissal? {
        return session.createYawnCriteria(DbShopifyBannerDismissalTable) { dismissals ->
            addEq(dismissals.brandLink, brandLinkId)
            addEq(dismissals.bannerType, bannerType)
        }.uniqueResult()
    }
}
