package com.faire.layout.exclusivity

import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.product_detail_page.producers.ExclusivityLocationProducer
import com.faire.product_detail_page.producers.FaireExclusivityZoneDataProducer
import com.faire.product_detail_page.producers.NeighboursEncodedIndexesProducer
import com.faire.proto.`data`.ExclusivityAreaSource
import com.faire.retailers.RadiusCalculator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LATITUDE = 43.4723
private const val LONGITUDE = -80.5449
private const val OVERRIDE_RESOLUTION = 8
private const val OVERRIDE_LAYERS = 4
private const val ONLINE_ONLY_BUSINESS_TYPE = "Online only"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ExclusivityZoneDataProducersTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var locationProducer: ExclusivityLocationProducer

    @Inject
    private lateinit var zoneDataProducer: FaireExclusivityZoneDataProducer

    @Inject
    private lateinit var neighboursProducer: NeighboursEncodedIndexesProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Test
    fun `produces the retailer's own zone and the grid disk around it`() {
        val retailerToken = seedRetailer()
        testSetupHelper.createRetailerExclusivityZone(
            retailerToken = retailerToken,
            resolution = OVERRIDE_RESOLUTION,
            layers = OVERRIDE_LAYERS,
        )

        val location = produceLocation(retailerToken)
        val zoneData = produceZoneData(retailerToken, location)
        val prefixes = produceNeighbours(retailerToken, location, zoneData)

        assertThat(location).isEqualTo(ExclusivityLocation(LATITUDE, LONGITUDE))
        with(zoneData!!) {
            assertThat(faireExclusivityZoneParameters.resolution).isEqualTo(OVERRIDE_RESOLUTION)
            assertThat(faireExclusivityZoneParameters.layers).isEqualTo(OVERRIDE_LAYERS)
            assertThat(faireExclusivityZoneSource).isEqualTo(ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION)
        }
        assertThat(prefixes).hasSize(1 + 3 * OVERRIDE_LAYERS * (OVERRIDE_LAYERS + 1))
        assertThat(prefixes).contains(ownPrefix())
    }

    @Test
    fun `produces no zone and no neighbours for an online only retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(
            token = retailerToken,
            isOnlineOnly = true,
            businessType = ONLINE_ONLY_BUSINESS_TYPE,
            bestAddressLatitude = LATITUDE,
            bestAddressLongitude = LONGITUDE,
        )

        val location = produceLocation(retailerToken)
        val zoneData = produceZoneData(retailerToken, location)

        assertThat(location).isNull()
        assertThat(zoneData).isNull()
        assertThat(produceNeighbours(retailerToken, location, zoneData)).isEmpty()
    }

    @Test
    fun `produces nothing when exclusivity computation is skipped`() {
        val retailerToken = seedRetailer()
        testSetupHelper.createRetailerExclusivityZone(
            retailerToken = retailerToken,
            resolution = OVERRIDE_RESOLUTION,
            layers = OVERRIDE_LAYERS,
        )

        assertThat(produceLocation(retailerToken, skip = true)).isNull()
        assertThat(produceZoneData(retailerToken, ExclusivityLocation(LATITUDE, LONGITUDE), skip = true)).isNull()
        assertThat(
            produceNeighbours(retailerToken, ExclusivityLocation(LATITUDE, LONGITUDE), zoneData(), skip = true),
        ).isEmpty()
    }

    @Test
    fun `produces nothing for a logged out session`() {
        assertThat(produceLocation(retailerToken = null)).isNull()
        assertThat(produceZoneData(retailerToken = null, location = null)).isNull()
        assertThat(produceNeighbours(retailerToken = null, location = null, zoneData = zoneData())).isEmpty()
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

    private fun zoneData(): RadiusCalculator.Companion.FaireExclusivityZoneData {
        return RadiusCalculator.Companion.FaireExclusivityZoneData(
            faireExclusivityZoneParameters = RadiusCalculator.FaireProtectionZoneParameters(
                resolution = OVERRIDE_RESOLUTION,
                layers = OVERRIDE_LAYERS,
            ),
            faireExclusivityZoneSource = ExclusivityAreaSource.RETAILER_CUSTOM_DEFINITION,
        )
    }

    private fun ownPrefix(): FaireEncodedH3Prefix = radiusCalculator.getEncodedH3IndexPrefixes(
        setOfNotNull(radiusCalculator.getValidatedH3FromLatLong(LATITUDE, LONGITUDE)),
        OVERRIDE_RESOLUTION,
    ).single()

    private fun produceLocation(retailerToken: Token<RETAILER>?, skip: Boolean = false): ExclusivityLocation? {
        return locationProducer.produces(
            retailerToken = retailerToken,
            shouldSkipExclusivityComputation = skip,
        )
    }

    private fun produceZoneData(
        retailerToken: Token<RETAILER>?,
        location: ExclusivityLocation?,
        skip: Boolean = false,
    ): RadiusCalculator.Companion.FaireExclusivityZoneData? {
        return zoneDataProducer.produces(
            retailerToken = retailerToken,
            exclusivityLocation = location,
            shouldSkipExclusivityComputation = skip,
        )
    }

    private fun produceNeighbours(
        retailerToken: Token<RETAILER>?,
        location: ExclusivityLocation?,
        zoneData: RadiusCalculator.Companion.FaireExclusivityZoneData?,
        skip: Boolean = false,
    ): Set<FaireEncodedH3Prefix> = neighboursProducer.produces(
        retailerToken = retailerToken,
        exclusivityLocation = location,
        faireExclusivityZoneData = zoneData,
        shouldSkipExclusivityComputation = skip,
    )
}
