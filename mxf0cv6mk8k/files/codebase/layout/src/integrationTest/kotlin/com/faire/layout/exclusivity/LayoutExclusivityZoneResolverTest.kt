package com.faire.layout.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.`data`.ExclusivityAreaSource
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RadiusCalculator.Companion.DEFAULT_PRODUCTION_ZONE_DATA
import com.faire.retailers.RadiusCalculator.Companion.STORED_RESOLUTION
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LATITUDE = 43.4723
private const val LONGITUDE = -80.5449
private const val STOREFRONT_LATITUDE = 45.4215
private const val STOREFRONT_LONGITUDE = -75.6972
private const val OVERRIDE_RESOLUTION = 8
private const val OVERRIDE_LAYERS = 4
private const val DS_RESOLUTION = 9L
private const val DS_LAYERS = 2L
private const val RETAILER_SCOPED_ZONE_VERSION = 2
private const val ONLINE_ONLY_BUSINESS_TYPE = "Online only"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutExclusivityZoneResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var resolver: LayoutExclusivityZoneResolver

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Test
    fun `retailer override wins and does not consult zone information`() {
        val retailerToken = seedRetailer()
        testSetupHelper.createRetailerExclusivityZone(
            retailerToken = retailerToken,
            resolution = OVERRIDE_RESOLUTION,
            layers = OVERRIDE_LAYERS,
        )
        testSetupHelper.createExclusivityZoneInformation(
            resolution = DS_RESOLUTION,
            layers = DS_LAYERS,
            h3Index = storedResolutionH3Index(),
            exclusivityZoneVersion = RETAILER_SCOPED_ZONE_VERSION,
        )

        val zoneData = resolveForRetailer(retailerToken)

        with(zoneData!!) {
            assertThat(faireExclusivityZoneParameters.resolution).isEqualTo(OVERRIDE_RESOLUTION)
            assertThat(faireExclusivityZoneParameters.layers).isEqualTo(OVERRIDE_LAYERS)
            assertThat(faireExclusivityZoneSource).isEqualTo(ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION)
        }
    }

    @Test
    fun `falls back to the DS defined zone when the retailer has no override`() {
        val retailerToken = seedRetailer()
        testSetupHelper.createExclusivityZoneInformation(
            resolution = DS_RESOLUTION,
            layers = DS_LAYERS,
            h3Index = storedResolutionH3Index(),
            exclusivityZoneVersion = RETAILER_SCOPED_ZONE_VERSION,
        )

        val zoneData = resolveForRetailer(retailerToken)

        with(zoneData!!) {
            assertThat(faireExclusivityZoneParameters.resolution).isEqualTo(DS_RESOLUTION.toInt())
            assertThat(faireExclusivityZoneParameters.layers).isEqualTo(DS_LAYERS.toInt())
            assertThat(faireExclusivityZoneSource).isEqualTo(ExclusivityAreaSource.FAIRE_H3_BASED)
        }
    }

    @Test
    fun `falls back to the default zone when neither an override nor DS data exists`() {
        val retailerToken = seedRetailer()

        val zoneData = resolveForRetailer(retailerToken)

        with(zoneData!!) {
            assertThat(faireExclusivityZoneParameters.resolution).isEqualTo(STORED_RESOLUTION)
            assertThat(faireExclusivityZoneParameters.layers).isEqualTo(DEFAULT_PRODUCTION_ZONE_DATA.layers)
            assertThat(faireExclusivityZoneSource).isEqualTo(ExclusivityAreaSource.FAIRE_H3_BASED)
        }
    }

    @Test
    fun `returns null when the retailer has no location and no override`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken, bestAddressLatitude = null, bestAddressLongitude = null)

        assertThat(resolveForRetailer(retailerToken)).isNull()
    }

    @Test
    fun `the storefront coordinates win over the best address coordinates`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = retailerToken,
            address = storefrontAddress(latitude = STOREFRONT_LATITUDE, longitude = STOREFRONT_LONGITUDE),
            bestAddressLatitude = LATITUDE,
            bestAddressLongitude = LONGITUDE,
        )

        assertThat(locationForRetailer(retailerToken))
            .isEqualTo(ExclusivityLocation(STOREFRONT_LATITUDE, STOREFRONT_LONGITUDE))
    }

    @Test
    fun `a storefront address without coordinates leaves the retailer without a location`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = retailerToken,
            address = storefrontAddress(latitude = null, longitude = null),
            bestAddressLatitude = LATITUDE,
            bestAddressLongitude = LONGITUDE,
        )

        assertThat(locationForRetailer(retailerToken)).isNull()
        assertThat(resolveForRetailer(retailerToken)).isNull()
    }

    @Test
    fun `an online only retailer has no exclusivity location`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = retailerToken,
            businessType = ONLINE_ONLY_BUSINESS_TYPE,
            bestAddressLatitude = LATITUDE,
            bestAddressLongitude = LONGITUDE,
        )

        assertThat(locationForRetailer(retailerToken)).isNull()
        assertThat(resolveForRetailer(retailerToken)).isNull()
    }

    @Test
    fun `findNeighboursEncodedIndexes is empty without zone data or without a location`() {
        val location = ExclusivityLocation(LATITUDE, LONGITUDE)
        val zoneData = RadiusCalculator.Companion.FaireExclusivityZoneData(
            faireExclusivityZoneParameters = RadiusCalculator.FaireProtectionZoneParameters(
                resolution = OVERRIDE_RESOLUTION,
                layers = OVERRIDE_LAYERS,
            ),
            faireExclusivityZoneSource = ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION,
        )

        assertThat(resolver.findNeighboursEncodedIndexes(null, location)).isEmpty()
        assertThat(resolver.findNeighboursEncodedIndexes(zoneData, null)).isEmpty()
    }

    @Test
    fun `findNeighboursEncodedIndexes covers the grid disk around the location`() {
        val zoneData = RadiusCalculator.Companion.FaireExclusivityZoneData(
            faireExclusivityZoneParameters = RadiusCalculator.FaireProtectionZoneParameters(
                resolution = OVERRIDE_RESOLUTION,
                layers = OVERRIDE_LAYERS,
            ),
            faireExclusivityZoneSource = ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION,
        )

        val prefixes = resolver.findNeighboursEncodedIndexes(zoneData, ExclusivityLocation(LATITUDE, LONGITUDE))

        val ownPrefix = radiusCalculator.getEncodedH3IndexPrefixes(
            setOfNotNull(radiusCalculator.getValidatedH3FromLatLong(LATITUDE, LONGITUDE)),
            OVERRIDE_RESOLUTION,
        ).single()
        assertThat(prefixes).contains(ownPrefix)
        assertThat(prefixes).hasSize(1 + 3 * OVERRIDE_LAYERS * (OVERRIDE_LAYERS + 1))
        assertThat(prefixes.map { it.h3Prefix.length }.distinct()).hasSize(1)
    }

    private fun seedRetailer(): Token<RETAILER> {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = retailerToken,
            bestAddressLatitude = LATITUDE,
            bestAddressLongitude = LONGITUDE,
        )
        return retailerToken
    }

    private fun storefrontAddress(latitude: Double?, longitude: Double?): Address {
        return Address(
            token = Token.generate<ADDRESS>().id,
            country = "USA",
            latitude = latitude,
            longitude = longitude,
        )
    }

    private fun storedResolutionH3Index(): String {
        return RadiusCalculator.H3.h3.h3ToString(
            RadiusCalculator.H3.h3.latLngToCell(LATITUDE, LONGITUDE, STORED_RESOLUTION),
        )
    }

    private fun locationForRetailer(retailerToken: Token<RETAILER>): ExclusivityLocation? {
        return transactor.callReplicaReadOnly { session ->
            resolver.getExclusivityLocation(session, retailerToken)
        }
    }

    private fun resolveForRetailer(
        retailerToken: Token<RETAILER>,
    ): RadiusCalculator.Companion.FaireExclusivityZoneData? {
        return transactor.callReplicaReadOnly { session ->
            resolver.getExclusivityZoneDataWithRetailer(
                session = session,
                retailerToken = retailerToken,
                location = resolver.getExclusivityLocation(session, retailerToken),
            )
        }
    }
}
