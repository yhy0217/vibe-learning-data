@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.country
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.gst_image.GstImageUrls
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxTopReorderedProductsByGstTradeZoneDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** The products a Stores Like Yours table holds for a retailer, with the Google store type they were read for. */
internal data class StoresLikeYoursStoreTypeProducts(
    val googleStoreType: String,
    val products: List<Token<PRODUCT>>,
)

/**
 * Reads the products most reordered by peers of the retailer's Google store type in the retailer's trade zone, hiding
 * the module when the retailer has no store type, trade zone or row. The list is cut to [limit], which callers set
 * above their tile cap to leave room for eligibility filtering.
 */
@Singleton
internal class DynamoTopReorderedProductsFetcher @Inject constructor(
    private val wireCache: WireCache,
    private val googleStoreTypeCache: RetailerGoogleStoreTypeCache,
    private val topReorderedProductsProvider: NuxTopReorderedProductsByGstTradeZoneDataProvider,
) {
    fun topReorderedProducts(
        retailerToken: Token<RETAILER>,
        limit: Int,
    ): StoresLikeYoursModuleResult<StoresLikeYoursStoreTypeProducts> {
        val googleStoreType = googleStoreTypeCache.getGoogleStoreType(retailerToken)
            ?.let(GstImageUrls::normalizeGoogleStoreType)
            ?: return StoresLikeYoursModuleResult.Hidden
        val tradeZone = wireCache.getRetailer(retailerToken)?.country()?.tradeZone
            ?: return StoresLikeYoursModuleResult.Hidden

        val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = googleStoreType, tradeZone = tradeZone)
        val products = topReorderedProductsProvider.getTopReorderedProducts(key)
            ?.takeIf { it.isNotEmpty() }
            ?.take(limit)
            ?: return StoresLikeYoursModuleResult.Hidden
        return StoresLikeYoursModuleResult.Available(
            data = StoresLikeYoursStoreTypeProducts(googleStoreType = googleStoreType, products = products),
        )
    }
}
