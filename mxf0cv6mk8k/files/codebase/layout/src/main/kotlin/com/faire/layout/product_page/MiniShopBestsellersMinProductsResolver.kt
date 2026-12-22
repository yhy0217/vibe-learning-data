package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MIN_PRODUCTS
import com.faire.settings.Settings

private const val MINI_SHOP_CAROUSEL_REDESIGN_MIN_PRODUCTS = 6

internal object MiniShopBestsellersMinProductsResolver {
    // The PDP redesign widens the mini-shop carousel from 5 to 6 tiles per row on xLarge web viewports, so require a
    // full row of products to avoid leaving the last slot empty. The minimum keys off the redesign alone (not the
    // client): the carousel is emitted once with responsive breakpoints, so we hold every client to the widest row's
    // count.
    fun resolve(settings: Settings, retailerSessionData: RetailerSessionData): Int {
        return if (PdpInfoHierarchyRedesignGate.isBelowTheFoldEnabled(settings, retailerSessionData)) {
            MINI_SHOP_CAROUSEL_REDESIGN_MIN_PRODUCTS
        } else {
            MINI_SHOP_CAROUSEL_MIN_PRODUCTS
        }
    }
}
