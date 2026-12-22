package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.product_detail_page.producers.ProductHeaderTagBadgesProducerGraph
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.layout.shared.HeaderTag
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches the PDP above-the-fold header tag badge row for `/product-promo-messages`, matching
 * `RealPdpHeaderTagBadgesFetcher` in backend-product-details-page.
 *
 * That module splits this into an interface in `backend-product-details-page-api` and an implementation, only
 * because the endpoint lives in a module that cannot see the product page's main source set. Both sides are in
 * this module here, so there is no interface.
 *
 * Returns an empty list for control traffic and logged-out viewers.
 *
 * `retailer` is the snapshot already loaded with product and brand in the endpoint replica transaction.
 * It is passed as `ProductHeaderTagBadgeRetailer` so promo and Insider badges stay internally consistent
 * with the rest of this response. Nested exclusivity still reads retailer independently.
 */
@Singleton
internal class PdpHeaderTagBadgesFetcher @Inject constructor(
    private val productHeaderTagBadgesProducerGraph: ProductHeaderTagBadgesProducerGraph,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val wireCache: WireCache,
) {
    fun fetch(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        brand: Brand,
        retailer: Retailer?,
    ): List<HeaderTag> {
        // Gated here as well as inside the graph's producers so control traffic runs no graph at all,
        // paying for neither the badge fetches nor the second promo-message assembly.
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return listOf()
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return listOf()

        return productHeaderTagBadgesProducerGraph.produce(
            productToken = productToken,
            product = wireCache.getProduct(productToken),
            brandToken = brandToken,
            brand = brand,
            retailer = retailer,
        )
    }
}
