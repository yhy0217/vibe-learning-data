package com.faire.vendor.ups

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.api.isIllegalArgumentException
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toDateTime
import com.faire.common.toDateTimeZone
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToGBP
import com.faire.proto.data.Address
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.ups.api.UpsPickupsApiException
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * This is an integration test that uses the real UPS pickups API
 * In order to run it, set the following config vars in BackendConfigKey.kt:
 *      UPS_ACCOUNT_NUMBER_???("")
 *      UPS_CLIENT_ID_???("")
 *      UPS_CLIENT_SECRET_???("")
 *      UPS_API_URL("") for all tests
 * where ??? is the pickup country tested.
 *
 * The credentials can be found UPS dev portal which access is in 1Password
 *
 * This test is intended to represent a set of test cases that should be covered if any
 * UPS configurations change.
 *
 * THESE TESTS MAKES REAL REQUESTS - USE WITH CAUTION
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external production service")
internal class UpsPickupsIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingUpsModule)
            }
        },
    ) {}

    @Inject
    private lateinit var upsClient: UpsPickupsApiClient

    @Inject
    private lateinit var shipmentsVendorLogKinesisRecorder: ShipmentsVendorLogKinesisRecorder

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    private val brandToken = Token.generate<BRAND>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()

    // Update these windows when testing production endpoints
    private val pickupWindow = ShipmentPickupWindow(
        earliestPickupAtTime = DateTime(2024, 3, 18, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
        latestPickupAtTime = DateTime(2024, 3, 18, 17, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
        timezone = DateTimes.BRITISH_TIMEZONE.toString(),
    )

    @Test
    fun `UK cancel pick up request returns true when cancel pick up is successful`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.UK_ADDRESS,
            isResidence = false,
        )

        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "LBS",
            ),
        )
        val pickupCustomerInfo = ShipmentPickupCustomerInfo(
            specialInstruction = "Leave at the door",
            companyName = "Pickup Proxy",
            contactName = "Pickup Manager",
            phone = Phone(
                number = "6785851399",
                extension = "911",
            ),
            referenceNumber = "CreatePickupRefJia",
        )

        val pickupCreationResponse = upsClient.createPickup(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            brandOrderToken = brandOrderToken,
            shipmentTokens = listOf(),
        )

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()

        val vendorPickupId = pickupCreationResponse.vendorPickupId!!
        val cancelPickupResponse = upsClient.cancelPickup(
            vendorPickupId = vendorPickupId,
            pickupCountry = Country.fromIsoCode(pickupLocation.pickupAddress?.country)!!,
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            shipmentTokens = listOf(),
            earliestPickupAt = pickupWindow.earliestPickupAtTime!!.toDateTime(),
            timeZone = pickupWindow.timezone!!.toDateTimeZone(),
        )
        assertThat(cancelPickupResponse.success).isTrue()
    }

    @Test
    fun `UK cancel pick up request returns error when pick up reference number is invalid`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.UK_ADDRESS,
            isResidence = false,
        )

        assertThatThrownBy {
            upsClient.cancelPickup(
                vendorPickupId = "invalidPRN",
                pickupCountry = Country.fromIsoCode(pickupLocation.pickupAddress?.country)!!,
                brandOrderToken = brandOrderToken,
                brandToken = brandToken,
                shipmentTokens = listOf(),
                earliestPickupAt = pickupWindow.earliestPickupAtTime!!.toDateTime(),
                timeZone = pickupWindow.timezone!!.toDateTimeZone(),
            )
        }.isInstanceOf(UpsPickupsApiException::class.java)
            .extracting("errorType")
            .isEqualTo(UpsPickupsApiException.ErrorType.INVALID_PICKUP_REFERENCE_NUMBER_02)
    }

    @Test
    fun `UK create pickup request has successful response`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.UK_ADDRESS,
            isResidence = false,
        )

        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "LBS",
            ),
        )
        val pickupCustomerInfo = ShipmentPickupCustomerInfo(
            specialInstruction = "Leave at the door",
            companyName = "Pickup Proxy",
            contactName = "Pickup Manager",
            phone = Phone(
                number = "6785851399",
                extension = "911",
            ),
            referenceNumber = "CreatePickupRefJia",
        )

        val pickupCreationResponse = upsClient.createPickup(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            brandOrderToken = brandOrderToken,
            shipmentTokens = listOf(),
        )

        assertThat(pickupCreationResponse).isNotNull()
        assertThat(pickupCreationResponse.vendorPickupId).isNotNull()
        assertThat(pickupCreationResponse.pickupCost).isEqualToGBP(2_00L)

        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(200)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("PickupCreationRequest")
            assertThat(responseJson).contains("PickupCreationResponse")
        }
    }

    @Test
    fun `UK get pickup rate request without pickup date has pickup rate(s) in response`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.UK_ADDRESS,
            isResidence = false,
        )

        val pickupRate = upsClient.getPickupRate(
            pickupLocation = pickupLocation,
            pickupWindow = null,
        )

        assertThat(pickupRate).isNotNull()
        assertThat(pickupRate.pickupCost).isEqualToGBP(2_00L)

        // Ensure vendor request and response is recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(200)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("PickupRateRequest")
            assertThat(responseJson).contains("PickupRateResponse")
        }
    }

    @Test
    fun `UK get pickup rate request with pickup date has pickup rate(s) in response`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.UK_ADDRESS,
            isResidence = false,
        )

        val pickupRate = upsClient.getPickupRate(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
        )

        assertThat(pickupRate).isNotNull()
        assertThat(pickupRate.pickupCost).isEqualToGBP(2_00L)
    }

    @Test
    fun `FRA get pickup rate request without pickup date has pickup rate(s) in response`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.FRANCE_ADDRESS,
            isResidence = false,
        )

        val pickupRate = upsClient.getPickupRate(
            pickupLocation = pickupLocation,
            pickupWindow = null,
        )

        assertThat(pickupRate).isNotNull()
        assertThat(pickupRate.pickupCost).isEqualToEUR(3_00L)
    }

    @Test
    fun `FRA get pickup rate request with pickup date has pickup rate(s) in response`() {
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = AddressFixtures.FRANCE_ADDRESS,
            isResidence = false,
        )

        val pickupRate = upsClient.getPickupRate(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
        )

        assertThat(pickupRate).isNotNull()
        assertThat(pickupRate.pickupCost).isEqualToEUR(3_00L)
    }

    @Test
    fun `get pickup rate throws error when pickup address is invalid`() {
        assertThatThrownBy {
            // invalid city
            val pickupLocation = ShipmentPickupLocation(
                pickupAddress = Address(address1 = "22 Berners St", country = "GBR", postalCode = "W1T 3LP"),
            )

            upsClient.getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = null,
            )
        }.isInstanceOf(UpsPickupsApiException::class.java)
            .extracting("errorType")
            .isEqualTo(UpsPickupsApiException.ErrorType.INVALID_PICKUP_ADDRESS_CITY)

        // API error should be recorded via Kinesis
        val records = getShipmentVendorLogRecords()
        with(records.single()) {
            assertThat(responseCode).isEqualTo(400)
            assertThat(requestMethod).isEqualTo("POST")
            assertThat(requestUrl).isNotEmpty()
            assertThat(requestJson).contains("PickupRateRequest")
            assertThat(responseJson).contains("errors")
        }

        assertThatThrownBy {
            // invalid address
            val pickupLocation = ShipmentPickupLocation(
                pickupAddress = Address(city = "London", country = "GBR", postalCode = "W1T 3LP"),
            )

            upsClient.getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = null,
            )
        }.isInstanceOf(UpsPickupsApiException::class.java)
            .extracting("errorType")
            .isEqualTo(UpsPickupsApiException.ErrorType.INVALID_PICKUP_ADDRESS_ADDRESS_LINE)

        assertThatThrownBy {
            // invalid postal code
            val pickupLocation = ShipmentPickupLocation(
                pickupAddress = Address(address1 = "22 Berners St", city = "London", country = "GBR"),
            )

            upsClient.getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = null,
            )
        }.isInstanceOf(UpsPickupsApiException::class.java)
            .extracting("errorType")
            .isEqualTo(UpsPickupsApiException.ErrorType.INVALID_PICKUP_ADDRESS_POSTAL_CODE)

        assertThatThrownBy {
            // null country
            val pickupLocation = ShipmentPickupLocation(
                pickupAddress = Address(address1 = "22 Berners St", city = "London", country = null, postalCode = "W1T 3LP"),
            )

            upsClient.getPickupRate(
                pickupLocation = pickupLocation,
                pickupWindow = null,
            )
        }.isIllegalArgumentException("pickup country cannot be null")

        // null pickupAddress
        assertThatThrownBy {
            upsClient.getPickupRate(
                pickupLocation = ShipmentPickupLocation(pickupAddress = null),
                pickupWindow = null,
            )
        }.isIllegalArgumentException("pickup address cannot be null")
    }

    private fun getShipmentVendorLogRecords(): List<ShipmentVendorLogRecord> {
        shipmentsVendorLogKinesisRecorder.flush()
        return kinesisFirehoseClient.getRecords(
            stream = KinesisFirehoseClient.SHIPMENTS_VENDOR_LOG,
        ) as List<ShipmentVendorLogRecord>
    }
}
