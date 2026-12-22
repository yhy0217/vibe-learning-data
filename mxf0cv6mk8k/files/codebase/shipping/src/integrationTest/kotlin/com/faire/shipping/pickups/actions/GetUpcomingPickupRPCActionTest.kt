package com.faire.shipping.pickups.actions

import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier.UPS
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.GetUpcomingPickupRpcRequest
import com.faire.shipping.proto.GetUpcomingPickupRpcResponse
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetUpcomingPickupRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var createPickupRPCAction: CreatePickupRPCAction

    @Inject
    private lateinit var getUpcomingPickupRPCAction: GetUpcomingPickupRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<TokenType.BRAND>
    private lateinit var addressToken: Token<TokenType.ADDRESS>
    private lateinit var brandOrderToken: Token<TokenType.BRAND_ORDER>
    private lateinit var shipmentToken: Token<TokenType.SHIPMENT>

    @BeforeEach
    fun setUp() {
        addressToken = shippingAddressSeeder.create()
        val retailerToken = shippingRetailerSeeder.create()
        brandToken = shippingBrandSeeder.create()
        transactor.callPrimary { session ->
            shipmentToken = dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                easyPostShipmentId = "shp_test_12345",
            ).token
        }
        brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brandToken,
        )
    }

    @Test
    fun `getUpcomingPickup returns null when no scheduled pickup exists`() {
        val request = GetUpcomingPickupRpcRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            pickupCarrier = UPS,
            pickupCarrierService = null,
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = getUpcomingPickup(request)
        assertThat(response.shipmentPickupInfo).isNull()
    }

    @Test
    fun `getUpcomingPickup returns pickup info when upcoming pickup exists for UPS`() {
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = clock.currentDateTime().plusDays(1).millis,
            latestPickupAtTime = clock.currentDateTime().plusDays(1).plusHours(2).millis,
            timezone = "Europe/London",
        )
        val pickupAddress = Address(
            name = "Test Sender",
            address1 = "123 Test St",
            city = "San Francisco",
            state = "CA",
            postalCode = "94105",
            country = "USA",
        )
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = pickupAddress,
            isResidence = false,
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
        val pickupItems = listOf(
            ShipmentPickupItem(
                quantity = "4",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "LBS",
                dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
            ),
        )

        val createRequest = CreatePickupRpcRequest(
            brandOrderToken = brandOrderToken.id,
            brandToken = brandToken.id,
            shipmentTokens = listOf(shipmentToken.id),
            pickupAddress = pickupAddress.copy(token = addressToken.id),
            pickupCarrier = UPS,
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            customsValue = null,
            brandCurrency = "USD",
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = actionScopedRequestInformationProvider.enteringActionScope {
            createPickupRPCAction.CreatePickup(createRequest)
        }
        val request = GetUpcomingPickupRpcRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            pickupCarrier = UPS,
            pickupCarrierService = null,
        )

        val response = getUpcomingPickup(request)
        with(response.shipmentPickupInfo!!) {
            assertThat(scheduledPickupToken).isEqualTo(createResponse.pickupInfo!!.scheduledPickupToken)
            assertThat(pickupCarrier).isEqualTo(UPS)
        }
    }

    @Test
    fun `verifyBrandOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to get upcoming pickup`() {
        val request = GetUpcomingPickupRpcRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            pickupCarrier = UPS,
            pickupCarrierService = null,
        )

        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        assertThatThrownBy {
            getUpcomingPickup(request)
        }.isForbidden()
    }

    @Test
    fun `verifyBrandOwnership allow employee with BUY_SHIPPING_RATE capability to create pickup`() {
        val request = GetUpcomingPickupRpcRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            pickupCarrier = UPS,
            pickupCarrierService = null,
        )

        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val response = getUpcomingPickup(request)
        assertThat(response.shipmentPickupInfo).isNull()
    }

    @Test
    fun `verifyBrandOwnership throws unauthorized when no session data`() {
        val request = GetUpcomingPickupRpcRequest(
            brandToken = brandToken.id,
            addressToken = addressToken.id,
            pickupCarrier = UPS,
            pickupCarrierService = null,
        )

        assertThatThrownBy {
            getUpcomingPickup(request)
        }.isUnauthorized()
    }

    private fun getUpcomingPickup(request: GetUpcomingPickupRpcRequest): GetUpcomingPickupRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            getUpcomingPickupRPCAction.GetUpcomingPickup(request)
        }
}
