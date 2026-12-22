package com.faire.layout.exclusivity

import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.RetailerExclusivityZoneQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.proto.data.ExclusivityAreaSource
import com.faire.retailers.ExclusivityZoneInformationQueries
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import com.faire.retailers.RadiusCalculator.Companion.STORED_RESOLUTION
import com.faire.retailers.RadiusCalculator.FaireProtectionZoneParameters
import com.faire.retailers.RadiusCalculator.H3.h3
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RETAILER_SCOPED_EXCLUSIVITY_ZONE_VERSION = 2

internal data class ExclusivityLocation(
    val latitude: Double,
    val longitude: Double,
)

@Singleton
internal class LayoutExclusivityZoneResolver @Inject constructor(
    private val zoneInformationQueries: ExclusivityZoneInformationQueries,
    private val radiusCalculator: RadiusCalculator,
    private val settings: Settings,
) {
    /**
     * Online-only retailers and retailers without coordinates have no exclusivity location.
     *
     * Mirrors `DbRetailer.bestExclusivityAddress`, which resolves `address ?: userShippingAddress` and then requires
     * both coordinates: a retailer holding a storefront address without coordinates has no location, and never falls
     * through to the shipping address. `bestAddressLatitude`/`bestAddressLongitude` carry the shipping coordinates
     * exactly when no storefront address exists, so they stand in for that second branch.
     */
    fun getExclusivityLocation(session: ReadSession, retailerToken: Token<RETAILER>): ExclusivityLocation? {
        val dbRetailer = RetailerQueries.findByTokenOrNull(session, retailerToken) ?: return null
        if (dbRetailer.isOnlineOnly()) return null
        val hasStorefrontAddress = dbRetailer.addressToken != null
        val latitude = if (hasStorefrontAddress) dbRetailer.addressLatitude else dbRetailer.bestAddressLatitude
        val longitude = if (hasStorefrontAddress) dbRetailer.addressLongitude else dbRetailer.bestAddressLongitude
        return ExclusivityLocation(latitude ?: return null, longitude ?: return null)
    }

    fun getExclusivityZoneDataWithRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        location: ExclusivityLocation?,
    ): FaireExclusivityZoneData? {
        val retailerDefinedProtectionZone = RetailerExclusivityZoneQueries.singleOrNullByRetailerToken(
            session = session,
            retailerToken = retailerToken,
        )?.let { FaireProtectionZoneParameters(it.resolution, it.layers) }
        if (retailerDefinedProtectionZone != null) {
            return FaireExclusivityZoneData(
                faireExclusivityZoneParameters = retailerDefinedProtectionZone,
                faireExclusivityZoneSource = ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION,
            )
        }

        if (location == null) return null

        val h3IndexKey = h3.h3ToString(h3.latLngToCell(location.latitude, location.longitude, STORED_RESOLUTION))

        return FaireExclusivityZoneData(
            faireExclusivityZoneParameters = zoneInformationQueries.getDsDefinedProtectionZoneData(
                session = session,
                h3Index = h3IndexKey,
                fallBackProtectionZoneData = radiusCalculator.getDefaultProtectionZoneData(retailerToken, settings),
                exclusivityZoneVersion = RETAILER_SCOPED_EXCLUSIVITY_ZONE_VERSION,
            ),
            faireExclusivityZoneSource = ExclusivityAreaSource.FAIRE_H3_BASED,
        )
    }

    fun findNeighboursEncodedIndexes(
        faireExclusivityZoneData: FaireExclusivityZoneData?,
        location: ExclusivityLocation?,
    ): Set<FaireEncodedH3Prefix> {
        if (faireExclusivityZoneData == null) return setOf()
        if (location == null) return setOf()
        val zoneParameters = faireExclusivityZoneData.faireExclusivityZoneParameters
        val h3Index = h3.latLngToCell(location.latitude, location.longitude, zoneParameters.resolution)

        return radiusCalculator.getEncodedH3IndexesBasedOnZoneData(h3Index, zoneParameters)
    }
}
