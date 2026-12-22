package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.common.mapNotNullValues
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3

internal data class CartsBrandShippingZoneCandidate(
    val token: Token<BRAND_SHIPPING_ZONE>,
    val shippingRegions: List<CartsBrandShippingRegion>,
)

internal data class CartsBrandShippingRegion(
    val country: ISO3166Alpha3,
    val stateOrProvince: StateOrProvince?,
)

internal object CartsBrandShippingZoneSelector {
    fun selectShippingZones(
        zonesByBrand: Map<Token<BRAND>, List<CartsBrandShippingZoneCandidate>>,
        country: ISO3166Alpha3,
        stateOrProvince: StateOrProvince?,
        supportedRegionCount: Int,
    ): Map<Token<BRAND>, Token<BRAND_SHIPPING_ZONE>> {
        return zonesByBrand.mapNotNullValues { (_, zones) ->
            val stateZone = stateOrProvince?.let { state ->
                zones.filter { zone ->
                    zone.shippingRegions.any {
                        it.country == country && it.stateOrProvince == state
                    }
                }.maxByOrNull { it.token.id }
            }
            val countryZone = zones.filter { zone ->
                zone.shippingRegions.any {
                    it.country == country && it.stateOrProvince == null
                }
            }.maxByOrNull { it.token.id }
            (
                stateZone ?: countryZone ?: zones.filter { zone ->
                    zone.shippingRegions.count { it.country == country } == supportedRegionCount
                }.maxByOrNull { it.token.id }
                )?.token
        }
    }
}
