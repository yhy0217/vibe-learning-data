package com.faire.vendor.dhl

import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.Country
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.dhl.api.DhlApiException
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * This is an integration test that uses the real DHL pickups API
 * In order to run it, set the following config vars in BackendConfigKey.kt:
 *   DHL_API_URL("https://express.api.dhl.com/mydhlapi/"),
 *   DHL_USERNAME(""),
 *   DHL_PASSWORD(""),
 *   DHL_ACCOUNT_NUMBER_NLD(""),
 * The credentials and access license number key can be found in 1Password
 *
 * This test is intended to represent a set of test cases that should be covered if any
 * DHL configurations change.
 *
 * THESE TESTS MAKES REAL REQUESTS - USE WITH CAUTION
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external production service")
internal class DhlPickupsIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingDhlModule)
            }
        },
    ) {}

    val FAKE_NETHERLANDS_ADDRESS: Address = Address(
        address1 = "Nieuwe Kerkstraat 84",
        city = "Amsterdam",
        postalCode = "105543",
        country = "NLD",
        latitude = 52.3638,
        longitude = 4.90551,
    )

    val DEFAULT_PICKUP_CUSTOMER_INFO = ShipmentPickupCustomerInfo(
        specialInstruction = "Leave at the door",
        companyName = "Pickup Proxy",
        contactName = "Pickup Manager",
        phone = Phone(
            number = "6785851399",
            extension = "911",
        ),
        referenceNumber = "CreatePickupRefJia",
    )

    val DEFAULT_CUSTOMS_VALUE = FaireMoney(amountCents = 30_00L, currency = "EUR")

    @Inject
    private lateinit var dhlClient: DhlPickupsApiClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shipmentsVendorLogKinesisRecorder: ShipmentsVendorLogKinesisRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    private val brandToken = Token.generate<BRAND>()

    // If running this test, please store the vendorPickupId and cancel it through postman API call
    @Test
    fun `Netherlands(NLD) create pickup request has successful response`() {
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "NL",
                weight = "5.5",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupCreationResponse = createPickup(pickupItems = pickupItems)

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost!!.amountCents).isEqualTo(0)
        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("plannedPickupDateAndTime")
            assertThat(responseJson).contains("dispatchConfirmationNumbers")
        }
    }

    @Test
    fun `Netherlands(NLD) create pickup request has successful response when weight has more than 3 decimals`() {
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "NL",
                weight = "5.512312",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupCreationResponse = createPickup(pickupItems = pickupItems)

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost!!.amountCents).isEqualTo(0)
        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("plannedPickupDateAndTime")
            assertThat(responseJson).contains("dispatchConfirmationNumbers")
        }
    }

    @Test
    fun `Netherlands(NLD) create pickup request has successful response when height is less than 1`() {
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "NL",
                weight = "5.512312",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 0.1f),
            ),
        )

        val pickupCreationResponse = createPickup(pickupItems = pickupItems)

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost!!.amountCents).isEqualTo(0)
        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.first()) {
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("plannedPickupDateAndTime")
            assertThat(responseJson).contains("dispatchConfirmationNumbers")
        }
    }

    @Test
    fun `Netherlands(NLD) create pickup request has successful response when address is longer than 45 characters`() {
        val longNetherlandAddress = Address(
            address1 = "Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat Nieuwe Kerkstraat 84",
            city = "Amsterdam",
            postalCode = "1018 EC",
            country = "NLD",
            latitude = 52.3638,
            longitude = 4.90551,
        )
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = longNetherlandAddress,
            isResidence = false,
        )

        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "NL",
                weight = "5.512312",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupCreationResponse = createPickup(
            pickupLocation = pickupLocation,
            pickupItems = pickupItems,
        )

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost!!.amountCents).isEqualTo(0)
        assertThat(pickupCreationResponse.pickupLocation!!.pickupAddress!!.address1!!.length).isEqualTo(45)
        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("plannedPickupDateAndTime")
            assertThat(responseJson).contains("dispatchConfirmationNumbers")
        }
    }

    @Test
    fun `does not throw exception when weight is invalid`() {
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "NL",
                weight = "INVALID_WEIGHT",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupCreationResponse = createPickup(pickupItems = pickupItems)

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost!!.amountCents).isEqualTo(0)
        assertThat(pickupCreationResponse.pickupLocation!!.pickupAddress!!.address1!!.length).isEqualTo(45)
        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(201)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("plannedPickupDateAndTime")
            assertThat(responseJson).contains("dispatchConfirmationNumbers")
        }
    }

    @Test
    fun `Netherlands(NLD) cancel pick up request returns true when cancel pick up is successful`() {
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = DateTimes.BRITISH_TIMEZONE.toString(),
        )
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        val pickupCreationResponse = createPickup(
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            brandOrderToken = brandOrderToken,
        )

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()

        val vendorPickupId = pickupCreationResponse.vendorPickupId!!
        val cancelPickupResponse = dhlClient.cancelPickup(
            vendorPickupId = vendorPickupId,
            pickupCountry = Country.fromIsoCode(NETHERLANDS_ADDRESS.country)!!,
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            shipmentTokens = listOf(),
            earliestPickupAt = pickupWindow.earliestPickupAtTime!!.toDateTime(),
            timeZone = pickupWindow.timezone!!.toDateTimeZone(),
        )
        assertThat(cancelPickupResponse.success).isTrue()
    }

    @Test
    fun `Netherlands(NLD) pick up request returns true when request contains pickupPoint`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = NETHERLANDS_ADDRESS,
            isResidence = false,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )

        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 8, 10, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 8, 10, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = DateTimes.BRITISH_TIMEZONE.toString(),
        )
        val brandOrderToken = Token.generate<BRAND_ORDER>()

        val pickupCreationResponse = createPickup(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            brandOrderToken = brandOrderToken,
        )

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()

        val vendorPickupId = pickupCreationResponse.vendorPickupId!!
        val cancelPickupResponse = dhlClient.cancelPickup(
            vendorPickupId = vendorPickupId,
            pickupCountry = Country.fromIsoCode(pickupLocation.pickupAddress?.country)!!,
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            shipmentTokens = listOf(),
            earliestPickupAt = pickupWindow.earliestPickupAtTime!!.toDateTime(),
            timeZone = pickupWindow.timezone!!.toDateTimeZone(),
        )
        assertThat(cancelPickupResponse.success).isTrue()
        assertThat(TestInfoAppender.takeLastMessagesContaining("\"location\":\"Side Door\"")).hasSize(1)
    }

    @Test
    fun `Netherlands(NLD) cancel pick up request returns error when pick up reference number is invalid`() {
        val earliestPickupAt = DateTime(2024, 7, 18, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis
        val timeZone = DateTimes.BRITISH_TIMEZONE.toString()

        assertThatThrownBy {
            dhlClient.cancelPickup(
                vendorPickupId = "invalidDispatchConfirmationNumber",
                pickupCountry = Country.fromIsoCode(NETHERLANDS_ADDRESS.country)!!,
                brandOrderToken = Token.generate(),
                brandToken = brandToken,
                shipmentTokens = listOf(),
                earliestPickupAt = earliestPickupAt.toDateTime(),
                timeZone = timeZone.toDateTimeZone(),
            )
        }.isInstanceOf(DhlApiException::class.java)
            .extracting("title")
            .isEqualTo("Pickup not found")
    }

    @Test
    fun `Netherlands get pickup rate request returns rate with a valid pickup address`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = NETHERLANDS_ADDRESS,
            isResidence = false,
        )

        val pickupRate = dhlClient.getPickupRate(
            pickupLocation = pickupLocation,
            pickupWindow = null,
        )

        assertThat(pickupRate).isNotNull()
        assertThat(pickupRate.pickupCost).isEqualToUSD(0L)

        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(200)
            assertThat(requestMethod).isEqualTo("GET")
            assertThat(requestUrl).isNotEmpty()
            assertThat(responseJson).contains("address")
        }
    }

    @Test
    fun `Netherlands get pickup rate request throws error when unknown postal code is passed`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = FAKE_NETHERLANDS_ADDRESS,
            isResidence = false,
        )

        assertThatThrownBy {
            dhlClient.getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = null,
            )
        }.isInstanceOf(DhlApiException::class.java)
            .extracting("message")
            .isEqualTo("Bad request")
    }

    private fun getShipmentVendorLogRecords(): List<ShipmentVendorLogRecord> {
        shipmentsVendorLogKinesisRecorder.flush()
        return kinesisFirehoseClient.getRecords(
            stream = KinesisFirehoseClient.SHIPMENTS_VENDOR_LOG,
        ) as List<ShipmentVendorLogRecord>
    }

    private fun createPickup(
        pickupLocation: ShipmentPickupLocation = ShipmentPickupLocation(
            pickupAddress = NETHERLANDS_ADDRESS,
            isResidence = false,
        ),
        pickupItems: List<ShipmentPickupItem> = listOf(),
        pickupWindow: ShipmentPickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = clock.currentDateTime().plusDays(2920).millis,
            latestPickupAtTime = clock.currentDateTime().plusDays(2920).plusHours(14).millis,
            timezone = DateTimeZone.UTC.toString(),
        ),
        pickupCustomerInfo: ShipmentPickupCustomerInfo = DEFAULT_PICKUP_CUSTOMER_INFO,
        brandOrderToken: Token<BRAND_ORDER> = Token.generate(),
    ): ShipmentPickupInfo {
        return dhlClient.createPickup(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            customValues = DEFAULT_CUSTOMS_VALUE,
            pickupCustomerInfo = pickupCustomerInfo,
            brandOrderToken = brandOrderToken,
            shipmentTokens = listOf(),
        )
    }
}
