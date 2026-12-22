@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.country
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.gst_image.GstImageUrls
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxTopStockedCategoriesByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxTopStockedCategory
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads the categories that retailers of the retailer's Google store type in the retailer's trade zone spend the most
 * on, hiding the module when the retailer has no store type, trade zone or row. The list is cut to the grid's
 * candidate cap, which leaves room for categories that cannot be resolved to be dropped before its tile cap applies.
 */
@Singleton
internal class DynamoTopStockedCategoriesFetcher @Inject constructor(
    private val wireCache: WireCache,
    private val googleStoreTypeCache: RetailerGoogleStoreTypeCache,
    private val topStockedCategoriesProvider: NuxTopStockedCategoriesByGstTradeZoneDataProvider,
) {
    fun topStockedCategories(
        retailerToken: Token<RETAILER>,
    ): StoresLikeYoursModuleResult<List<NuxTopStockedCategory>> {
        val googleStoreType = googleStoreTypeCache.getGoogleStoreType(retailerToken)
            ?.let(GstImageUrls::normalizeGoogleStoreType)
            ?: return StoresLikeYoursModuleResult.Hidden
        val tradeZone = wireCache.getRetailer(retailerToken)?.country()?.tradeZone
            ?: return StoresLikeYoursModuleResult.Hidden

        val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = googleStoreType, tradeZone = tradeZone)
        val categories = topStockedCategoriesProvider.getTopStockedCategories(key)
            ?.take(StoresLikeYoursHubCategoryGridBuilder.MAX_CANDIDATE_CATEGORIES)
            ?: return StoresLikeYoursModuleResult.Hidden
        return categories.asModuleResult()
    }
}
