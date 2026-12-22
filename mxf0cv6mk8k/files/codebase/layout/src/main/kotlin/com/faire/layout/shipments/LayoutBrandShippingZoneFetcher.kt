package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullValues
import com.faire.core.cache.ActionScopedCacheProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.BrandShippingZoneQueries
import com.faire.layout.persistence.DbBrandShippingZone
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.SupportedShippingRegionFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.fromAddress
import com.faire.shipments.data.toShippingRegion
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Layout implementation of [BrandShippingZoneFetcher], reading the replicated [DbBrandShippingZone] view.
 */
@Singleton
internal class LayoutBrandShippingZoneFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val supportedShippingRegionFetcher: SupportedShippingRegionFetcher,
    actionScopedCacheProvider: ActionScopedCacheProvider,
) : BrandShippingZoneFetcher {
    private val zoneReads = actionScopedCacheProvider
        .getCache<Unit, ConcurrentHashMap<ZoneLookup, Lazy<Map<Token<BRAND>, BrandShippingZone>>>>(
            "layout-product-promo-shipping-zones",
        )

    fun <T> withMemoizedShippingZones(block: () -> T): T {
        if (zoneReads.get(Unit).value != null) return block()

        zoneReads.set(Unit, ConcurrentHashMap())
        try {
            return block()
        } finally {
            zoneReads.delete(Unit)
        }
    }

    override fun fetchBrandShippingZones(
        brandTokens: Set<Token<BRAND>>,
        shippingAddress: ShippingCostEstimateAddress,
    ): Map<Token<BRAND>, BrandShippingZone> {
        val shippingRegion = shippingAddress.toShippingRegion()
        val country = shippingRegion?.country
        if (country == null) {
            logger.warn("Shipping country unknown, cannot fetch shipping zones.")
            return mapOf()
        }

        val stateOrProvince = shippingRegion.stateOrProvince
        val memo = zoneReads.get(Unit).value ?: return readShippingZones(brandTokens, country, stateOrProvince)
        val lookup = ZoneLookup(brandTokens.toSet(), country, stateOrProvince)
        return memo.computeIfAbsent(lookup) {
            lazy { readShippingZones(it.brandTokens, it.country, it.stateOrProvince) }
        }.value
    }

    override fun getGuaranteedFreeShippingZoneMinAmount(
        brandToken: Token<BRAND>,
        shippingAddress: Address,
    ): FaireMoney? {
        val brandShippingZone = fetchBrandShippingZones(
            brandTokens = setOf(brandToken),
            shippingAddress = ShippingCostEstimateAddress.fromAddress(shippingAddress),
        )[brandToken]

        return brandShippingZone?.freeShippingInformation?.minOrderAmount
    }

    private fun readShippingZones(
        brandTokens: Set<Token<BRAND>>,
        country: ISO3166Alpha3,
        stateOrProvince: StateOrProvince?,
    ): Map<Token<BRAND>, BrandShippingZone> {
        return transactor.callReplicaReadOnly { session ->
            getRegionBasedZones(session, brandTokens, country, stateOrProvince)
                .mapValues { wireAdapter.toWire(it.value) }
        }
    }

    private fun getRegionBasedZones(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
        country: ISO3166Alpha3,
        stateOrProvince: StateOrProvince?,
    ): Map<Token<BRAND>, DbBrandShippingZone> {
        val zonesByBrandCountry = BrandShippingZoneQueries.getShippingZonesByBrandCountry(
            session = session,
            brandToken = brandTokens,
            country = Country.fromIsoCode(country)!!,
        )

        val matchingZones = zonesByBrandCountry.mapNotNullValues { (_, dbBrandShippingZones) ->
            dbBrandShippingZones.firstOrNull { dbBrandShippingZone ->
                dbBrandShippingZone.shippingRegions.firstOrNull { dbShippingRegion ->
                    val isSameCountry = dbShippingRegion.country.iso3166alpha3 == country
                    val isCountryZone = (dbShippingRegion.stateOrProvince == null)
                    val isStateOrProvinceZone = (dbShippingRegion.stateOrProvince == stateOrProvince)
                    isSameCountry && (isCountryZone || isStateOrProvinceZone)
                } != null
            }
        }

        val brandsWithoutZones = brandTokens - matchingZones.keys
        val otherZones = if (brandsWithoutZones.isNotEmpty()) {
            val supportedRegionsFromShippingCountry = supportedShippingRegionFetcher.getSupportedShippingRegions()
                .filter { it.country == country }

            zonesByBrandCountry
                .filterKeys { brandToken -> brandToken in brandsWithoutZones }
                .mapNotNullValues { (_, dbBrandShippingZones) ->
                    dbBrandShippingZones.firstOrNull { dbBrandShippingZone ->
                        dbBrandShippingZone.shippingRegions.count { region -> region.country.iso3166alpha3 == country } ==
                            supportedRegionsFromShippingCountry.size
                    }
                }
        } else {
            mapOf()
        }
        return matchingZones + otherZones
    }

    private data class ZoneLookup(
        val brandTokens: Set<Token<BRAND>>,
        val country: ISO3166Alpha3,
        val stateOrProvince: StateOrProvince?,
    )
}
