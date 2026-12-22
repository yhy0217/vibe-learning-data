@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.country
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.gst_image.GstImageUrls
import com.faire.retailers.nux.NuxBrandYouMightLikeByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads the brands most ordered by retailers of the retailer's Google store type in the retailer's trade zone, best
 * first and without repeats, hiding the module when the retailer has no store type, trade zone or row. The list is cut
 * to the carousel's candidate cap, which leaves room for its eligibility filtering to drop some before its tile cap
 * applies.
 */
@Singleton
internal class DynamoBrandYouMightLikeFetcher @Inject constructor(
    private val wireCache: WireCache,
    private val googleStoreTypeCache: RetailerGoogleStoreTypeCache,
    private val brandYouMightLikeProvider: NuxBrandYouMightLikeByGstTradeZoneDataProvider,
) {
    fun brands(retailerToken: Token<RETAILER>): StoresLikeYoursModuleResult<List<Token<BRAND>>> {
        val googleStoreType = googleStoreTypeCache.getGoogleStoreType(retailerToken)
            ?.let(GstImageUrls::normalizeGoogleStoreType)
            ?: return StoresLikeYoursModuleResult.Hidden
        val tradeZone = wireCache.getRetailer(retailerToken)?.country()?.tradeZone
            ?: return StoresLikeYoursModuleResult.Hidden

        val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = googleStoreType, tradeZone = tradeZone)
        val brands = brandYouMightLikeProvider.getBrandsYouMightLike(key)
            ?.distinct()
            ?.take(StoresLikeYoursHubBrandsProducerRecommender.MAX_CANDIDATE_BRANDS)
            ?: return StoresLikeYoursModuleResult.Hidden
        return brands.asModuleResult()
    }
}
