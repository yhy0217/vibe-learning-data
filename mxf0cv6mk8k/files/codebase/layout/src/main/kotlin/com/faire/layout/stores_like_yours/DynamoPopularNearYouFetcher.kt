@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailers.country
import com.faire.layout.retailers.retailerToken
import com.faire.layout.retailers.shippingCountry
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.gst_image.GstImageUrls
import com.faire.retailers.nux.NuxPopularNearYouByGstLocationDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads the products popular among retailers of the retailer's Google store type near the retailer's shipping address,
 * falling back from the city to the state to the country, and hiding the module when the retailer has no store type or
 * no level has a row. The list is cut to [limit], which callers set above their tile cap to leave room for eligibility
 * filtering.
 */
@Singleton
internal class DynamoPopularNearYouFetcher @Inject constructor(
    private val googleStoreTypeCache: RetailerGoogleStoreTypeCache,
    private val popularNearYouProvider: NuxPopularNearYouByGstLocationDataProvider,
) {
    fun popularNearYou(
        retailer: LayoutRetailer,
        limit: Int,
    ): StoresLikeYoursModuleResult<StoresLikeYoursStoreTypeProducts> {
        val retailerToken = retailer.retailerToken() ?: return StoresLikeYoursModuleResult.Hidden
        val googleStoreType = googleStoreTypeCache.getGoogleStoreType(retailerToken)
            ?.let(GstImageUrls::normalizeGoogleStoreType)
            ?: return StoresLikeYoursModuleResult.Hidden

        val shippingCountry = retailer.shippingCountry()
        val locations = if (shippingCountry != null) {
            StoresLikeYoursLocationKeyBuilder.build(
                city = retailer.shippingCity,
                state = retailer.shippingStateOrProvince,
                country = shippingCountry,
            )
        } else {
            val country = retailer.country() ?: return StoresLikeYoursModuleResult.Hidden
            StoresLikeYoursLocationKeyBuilder.build(city = null, state = null, country = country)
        }
        val products = popularNearYouProvider.getPopularNearYou(googleStoreType, locations)
            ?.take(limit)
            ?: return StoresLikeYoursModuleResult.Hidden
        return StoresLikeYoursModuleResult.Available(
            data = StoresLikeYoursStoreTypeProducts(googleStoreType = googleStoreType, products = products),
        )
    }
}
