package com.faire.shipments

import com.faire.address.Country
import com.faire.carts.persistence.BrandShippingZoneQueries
import com.faire.carts.persistence.DbBrandShippingZone
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.toShippingRegion
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Carts implementation of [BrandShippingZoneFetcher]. Not yet supported.
 */
@Singleton
internal class CartsBrandShippingZoneFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val supportedShippingRegionFetcher: SupportedShippingRegionFetcher,
) : BrandShippingZoneFetcher {
    override fun fetchBrandShippingZones(
        brandTokens: Set<Token<BRAND>>,
        shippingAddress: ShippingCostEstimateAddress,
    ): Map<Token<BRAND>, BrandShippingZone> {
        val shippingRegion = shippingAddress.toShippingRegion()
        if (shippingRegion?.country == null) {
            logger.warn("Shipping country unknown, cannot fetch shipping zones.")
            return mapOf()
        }

        return transactor.callReplicaReadOnly { session ->
            getRegionBasedZones(session, brandTokens, shippingRegion.country!!, shippingRegion.stateOrProvince)
                .mapValues { wireAdapter.toWire(it.value) }
        }
    }

    override fun getGuaranteedFreeShippingZoneMinAmount(
        brandToken: Token<BRAND>,
        shippingAddress: Address,
    ): FaireMoney? {
        TODO("Not yet implemented")
    }

    private fun getRegionBasedZones(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        country: ISO3166Alpha3,
        stateOrProvince: StateOrProvince?,
    ): Map<Token<BRAND>, DbBrandShippingZone> {
        val zonesByBrand = BrandShippingZoneQueries.getShippingZonesByBrandCountry(
            session = session,
            brandToken = brandTokens,
            country = Country.fromIsoCode(country)!!,
        )
        val supportedRegionCount = supportedShippingRegionFetcher.getSupportedShippingRegions()
            .count { it.country == country }
        val selectedZoneTokens = CartsBrandShippingZoneSelector.selectShippingZones(
            zonesByBrand = zonesByBrand.mapValues { (_, zones) ->
                zones.map { zone ->
                    CartsBrandShippingZoneCandidate(
                        token = zone.token,
                        shippingRegions = zone.shippingRegions.map { region ->
                            CartsBrandShippingRegion(
                                country = region.country.iso3166alpha3,
                                stateOrProvince = region.stateOrProvince,
                            )
                        },
                    )
                }
            },
            country = country,
            stateOrProvince = stateOrProvince,
            supportedRegionCount = supportedRegionCount,
        )
        return selectedZoneTokens.mapValues { (brandToken, zoneToken) ->
            zonesByBrand.getValue(brandToken).first { it.token == zoneToken }
        }
    }
}
