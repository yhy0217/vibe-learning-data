package com.faire.shipments

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.fromJson
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toDimension
import com.faire.core.protos.toUnit
import com.faire.core.protos.toWeight
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostParcel
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS
import com.faire.shipments.CoreShipmentSetting.ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.service.toEasyPostParcel
import com.faire.shipping.TestShippingAppModule
import com.faire.test.RunJobs
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FEDEX_LIST_RATE_CENTS_FORMATTED
import com.faire.vendor.easypost.FakeEasyPostServiceApi.Companion.FEDEX_RATE_CENTS_FORMATTED
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentPhysicalMeasurementsTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private val brandToken = Token.generate<BRAND>()
    private val originAddressToken = Token.generate<ADDRESS>()
    private val destinationAddressToken = Token.generate<ADDRESS>()
    private lateinit var parcel: Parcel
    private lateinit var expectedPersistedDimension: Dimension
    private lateinit var optimizedEasyPostParcel: EasyPostParcel

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )

        parcel = Parcel(
            dimension = Dimension(
                length = 10.0,
                width = 11.0,
                height = 12.0,
                unit = DistanceUnit.INCHES,
            ),
            weight = Weight(
                weightValue = 70.0,
                weightUnit = MassUnit.POUNDS,
            ),
        )
        val sortedDimensions = listOf(
            parcel.dimension!!.length!!,
            parcel.dimension!!.width!!,
            parcel.dimension!!.height!!,
        ).sortedDescending()
        expectedPersistedDimension = Dimension(
            length = sortedDimensions[0],
            width = sortedDimensions[1],
            height = sortedDimensions[2],
            unit = parcel.dimension!!.unit,
        )
        optimizedEasyPostParcel = parcel.toEasyPostParcel().copy(
            length = expectedPersistedDimension.length!!.toFloat(),
            width = expectedPersistedDimension.width!!.toFloat(),
            height = expectedPersistedDimension.height!!.toFloat(),
        )
    }

    @RunJobs
    @Test
    fun `should persist shipment physical measurements when creating SWF shipments - UPS DAP disabled`() {
        settingsMutator.writeSingleValue(ENABLE_UPS_DAP_CARRIER_ACCOUNT_260207, false)

        val shippingRatesResponse = getShipWithFaireShippingRates(
            parcels = listOf(parcel),
            shouldFilter = true,
        )
        val shipmentToken = buyShipWithFaireShippingRate(
            rate = shippingRatesResponse.rates.first(),
            signatureRequired = false,
            shippingAndHandlingCost = moneyOf(5L, USD),
        )

        transactor.callReplicaReadOnly { session ->
            val dbShipmentPhysicalMeasurements = ShipmentPhysicalMeasurementsQueries
                .findByShipmentToken(session, shipmentToken)
                .single()
            val measurements: Measurements = wireAdapter.toWire(dbShipmentPhysicalMeasurements.physicalMeasurements)

            // Measurements are converted to OUNCES/INCHES because of EasyPost API unit
            assertThat(measurements.toWeight()).isEqualTo(parcel.weight!!.toUnit(MassUnit.OUNCES))
            assertThat(measurements.toDimension()).isEqualTo(expectedPersistedDimension)
            assertThat(dbShipmentPhysicalMeasurements.source).isEqualTo(ShipmentDataSource.FAIRE)
        }
    }

    @RunJobs
    @Test
    fun `should persist shipment physical measurements when creating SWF shipments`() {
        val fedExRate = EasyPostRate(
            carrier = "FEDEX",
            service = "FEDEX_GROUND",
            rate = FEDEX_RATE_CENTS_FORMATTED,
            list_rate = FEDEX_LIST_RATE_CENTS_FORMATTED,
            currency = "USD",
            list_currency = "USD",
            retail_currency = "USD",
            carrier_account_id = "fedex_account_id",
            id = "FEDEX",
        )

        // Enqueue rates for the general producer
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(optimizedEasyPostParcel to listOf(fedExRate)),
            fromAddress = USA_ADDRESS.toEasyPostAddress(),
            toAddress = USA_ADDRESS_NEW_YORK.toEasyPostAddress(),
        )

        // Enqueue empty rates for the UPS DAP producer
        // (UPS DAP only applies to USA->USA shipments with a UPS DAP carrier account)
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(optimizedEasyPostParcel to listOf()),
            fromAddress = USA_ADDRESS.toEasyPostAddress(),
            toAddress = USA_ADDRESS_NEW_YORK.toEasyPostAddress(),
        )

        val shippingRatesResponse = getShipWithFaireShippingRates(
            parcels = listOf(parcel),
            shouldFilter = true,
        )
        val shipmentToken = buyShipWithFaireShippingRate(
            rate = shippingRatesResponse.rates.first(),
            signatureRequired = false,
            shippingAndHandlingCost = moneyOf(5L, USD),
        )

        transactor.callReplicaReadOnly { session ->
            val dbShipmentPhysicalMeasurements = ShipmentPhysicalMeasurementsQueries
                .findByShipmentToken(session, shipmentToken)
                .single()
            val measurements: Measurements = wireAdapter.toWire(dbShipmentPhysicalMeasurements.physicalMeasurements)

            // Measurements are converted to OUNCES/INCHES because of EasyPost API unit
            assertThat(measurements.toWeight()).isEqualTo(parcel.weight!!.toUnit(MassUnit.OUNCES))
            assertThat(measurements.toDimension()).isEqualTo(expectedPersistedDimension)
            assertThat(dbShipmentPhysicalMeasurements.source).isEqualTo(ShipmentDataSource.FAIRE)
        }
    }

    private fun getShipWithFaireShippingRates(
        parcels: List<Parcel>,
        shouldFilter: Boolean,
    ): GetShipWithFaireShippingRatesResponse = shipWithFaireTestHelper.getShipWithFaireShippingRates(
        brandToken = brandToken,
        parcels = parcels,
        fromAddress = fromAddress,
        toAddress = toAddress,
        shouldFilter = shouldFilter,
    )

    private fun buyShipWithFaireShippingRate(
        rate: ShippingRate,
        signatureRequired: Boolean,
        shippingAndHandlingCost: FaireMoney,
    ): Token<SHIPMENT> = shipWithFaireTestHelper.buyShipWithFaireShippingRate(
        brandToken = brandToken,
        rate = rate,
        originAddressToken = originAddressToken,
        destinationAddressToken = destinationAddressToken,
        shippingAndHandlingCost = shippingAndHandlingCost,
        isSignatureRequired = signatureRequired,
    ).shipmentEvents.single().token

    private val fromAddress = ExpandedAddress(
        address = USA_ADDRESS,
        company = "Test",
        email = null,
        phoneNumber = "555-555-5555",
    )
    private val toAddress = ExpandedAddress(
        address = USA_ADDRESS_NEW_YORK,
        company = "Test",
        email = null,
        phoneNumber = "555-555-5555",
    )

    private fun Address.toEasyPostAddress(): EasyPostAddress {
        return EasyPostAddress(
            country = country,
            city = city,
            state = state,
            zip = postalCode,
            street1 = address1,
            street2 = address2,
            phone = "555-555-5555",
            name = name,
        )
    }
}
