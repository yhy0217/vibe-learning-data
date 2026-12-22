package com.faire.vendor.fedex

import com.faire.address.Country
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
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * This is an integration test that uses the real FedEx pickups API
 * In order to run it, set the following config vars in BackendConfigKey.kt:
 *   FEDEX_API_URL("https://apis-sandbox.fedex.com") for production set as https://apis.fedex.com
 *   FEDEX_ACCOUNT_NUMBER_???("") for sandbox endpoint testing set account number to 740561073
 *   FEDEX_CLIENT_ID_???("")
 *   FEDEX_CLIENT_SECRET_???("")
 * where ??? is the pickup country tested.
 *
 * The credentials can be found FedEx dev portal which access is in 1Password.
 * They can also be retrieved from AWS parameter store by asking in #platform-task-requests.
 *
 * This test is intended to represent a set of test cases that should be covered if any
 * FedEx configurations change.
 *
 * THESE TESTS MAKES REAL REQUESTS - USE WITH CAUTION
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Interacts with external production service")
internal class FedExPickupsIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingFedExModule)
            }
        },
    ) {}

    @Inject
    private lateinit var fedExClient: FedExPickupsApiClient

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var transactor: Transactor

    private val brandToken = Token.generate<BRAND>()
    private val brandOrderToken = Token.generate<BRAND_ORDER>()

    @Test
    fun `create and cancel pickup`() {
        val shipmentTokens = transactor.callPrimary { session ->
            listOf(dbShippingShipmentFactory.create(session = session, service = "FEDEX_EXPRESS_SAVER").token)
        }

        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = Address(
                address1 = "126 Ship Street",
                address2 = "Suite 302",
                city = "Memphis",
                stateOrProvince = StateOrProvince.USA_TN,
                postalCode = "38017",
                country = Country.USA.iso3166alpha3.name,
            ),
            isResidence = false,
        )

        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "1",
                destinationCountryCode = "US",
                weight = "6.0",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 10.0f, width = 11.0f, height = 12.0f),
            ),
        )
        val pickupCustomerInfo = ShipmentPickupCustomerInfo(
            specialInstruction = "Leave at the door",
            companyName = "Pickup Proxy",
            contactName = "Pickup Manager",
            phone = Phone(
                number = "555 987 1234",
            ),
            referenceNumber = "CreatePickupRef",
        )

        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = 1721390400000,
            latestPickupAtTime = 1721419200000,
            timezone = DateTimes.EASTERN_TIMEZONE.toString(),
        )

        val createPickupResponse = fedExClient.createPickup(
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            brandOrderToken = brandOrderToken,
            shipmentTokens = shipmentTokens,
        )
        assertThat(createPickupResponse).isNotNull()

        val cancelPickupResponse = fedExClient.cancelPickup(
            vendorPickupId = createPickupResponse.vendorPickupId!!,
            pickupCountry = Country.fromIsoCode(pickupLocation.pickupAddress?.country)!!,
            brandOrderToken = brandOrderToken,
            brandToken = brandToken,
            shipmentTokens = shipmentTokens,
            earliestPickupAt = pickupWindow.earliestPickupAtTime!!.toDateTime(),
            timeZone = pickupWindow.timezone!!.toDateTimeZone(),
        )
        assertThat(cancelPickupResponse.success).isTrue()
    }
}
