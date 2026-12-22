package com.faire.shipping.pickups.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState.SCHEDULED
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCarrier.DHLEXPRESS
import com.faire.proto.shipping.api.ShipmentPickupCarrier.FEDEX
import com.faire.proto.shipping.api.ShipmentPickupCarrier.UPS
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.proto.ups.UpsErrorResponse.Response.Error
import com.faire.shipments.ScheduledPickupEvent
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipments.ScheduledPickupShipmentQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.CreatePickupRpcResponse
import com.faire.vendor.fedex.api.FakeFedExServiceApi
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import com.faire.vendor.ups.ShipmentPickupServiceException
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import com.google.gson.Gson
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UPS_NON_SERVICEABLE_AREA_ERROR_CODE = "9510116"
private const val UPS_NON_SERVICEABLE_AREA_ERROR_MESSAGE = "Non-serviceable area"
private const val UPS_NON_SERVICEABLE_AREA_LOCALIZATION_KEY =
    "shipment_pickups.error.non_serviceable_area"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CreatePickupRPCActionTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var createPickupRPCAction: CreatePickupRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var upsServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>

    @Inject
    private lateinit var fedExServiceApis: Map<FedExServiceAccount, @JvmSuppressWildcards FedExServiceApi>

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var gson: Gson

    private lateinit var brandToken: Token<TokenType.BRAND>
    private lateinit var brandOrderToken: Token<TokenType.BRAND_ORDER>
    private lateinit var shipmentToken: Token<TokenType.SHIPMENT>
    private lateinit var addressToken: Token<TokenType.ADDRESS>
    private val pickupAddress = Address(
        name = "Test Sender",
        address1 = "123 Test St",
        city = "San Francisco",
        state = "CA",
        postalCode = "94105",
        country = "USA",
    )
    private val pickupLocation = ShipmentPickupLocation(
        pickupAddress = pickupAddress,
        isResidence = false,
    )
    private val pickupCustomerInfo = ShipmentPickupCustomerInfo(
        specialInstruction = "Leave at the door",
        companyName = "Pickup Proxy",
        contactName = "Pickup Manager",
        phone = Phone(
            number = "6785851399",
            extension = "911",
        ),
        referenceNumber = "CreatePickupRefJia",
    )
    private val pickupItems = listOf(
        ShipmentPickupItem(
            quantity = "4",
            destinationCountryCode = "US",
            weight = "5.5",
            unitOfMeasurement = "LBS",
            dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
        ),
    )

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
        upsServiceApis.values.filterIsInstance<FakeUpsServiceApi>().forEach { it.reset() }
    }

    @Test
    fun `createPickup creates a pickup successfully for UPS`() {
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = createPickup(request)
        with(response.pickupInfo!!) {
            assertThat(vendorPickupId).isNotNull()
            assertThat(pickupCost).isEqualToGBP(1_00L)
            assertThat(scheduledPickupToken).isNotNull()
        }
        transactor.callPrimaryReadOnly { session ->
            val scheduledPickupToken = response.pickupInfo!!.scheduledPickupToken!!.toToken<SCHEDULED_PICKUP>()
            with(ScheduledPickupQueries.findByToken(session, scheduledPickupToken)) {
                assertThat(brandToken).isEqualTo(this@CreatePickupRPCActionTest.brandToken)
                assertThat(addressToken).isEqualTo(this@CreatePickupRPCActionTest.addressToken)
                assertThat(retailerToken).isNull()
                assertThat(ownerToken()).isEqualTo(this@CreatePickupRPCActionTest.brandToken)
                assertThat(shipmentToken).isNull()
                assertThat(scheduledPickupShipments.map { it.shipmentToken })
                    .containsExactly(this@CreatePickupRPCActionTest.shipmentToken)
            }
            with(gson.fromJson<ScheduledPickupEvent>(response.scheduledPickupEventJson!!)) {
                assertThat(token).isEqualTo(scheduledPickupToken)
                assertThat(state).isEqualTo(SCHEDULED)
                assertThat(performCerReplication).isFalse()
            }
        }
    }

    @Test
    fun `createPickup returns the active pickup for the same shipments`() {
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val firstResponse = createPickup(request)

        val fakeApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        fakeApi.failNextCreatePickup(
            error = Error(
                code = "9510114",
                message = "Unexpected second carrier request",
            ),
        )
        val secondResponse = createPickup(request)

        with(secondResponse.pickupInfo!!) {
            assertThat(scheduledPickupToken).isEqualTo(firstResponse.pickupInfo!!.scheduledPickupToken)
            assertThat(vendorPickupId).isEqualTo(firstResponse.pickupInfo!!.vendorPickupId)
        }
    }

    @Test
    fun `createPickup uses DAP UPS pickup service for UPS DAP shipment`() {
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        shipmentToken = createUpsDapShipment()
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        createPickup(request)

        assertThat(regularUpsApi.lastCreatePickupRequest).isNull()
        assertThat(upsDapApi.lastCreatePickupRequest).isNotNull()
    }

    @Test
    fun `createPickup uses regular UPS service for Canada UPS DAP shipment`() {
        val canadaUpsApi = upsServiceApis[UpsServiceAccount.UPS_CAN] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        shipmentToken = createUpsDapShipment()
        val canadaPickupAddress = pickupAddress.copy(token = addressToken.id, country = "CAN")
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS, canadaPickupAddress)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        createPickup(request)

        assertThat(canadaUpsApi.lastCreatePickupRequest).isNotNull()
        assertThat(upsDapApi.lastCreatePickupRequest).isNull()
    }

    @Test
    fun `createPickup throw exception for UPS`() {
        val fakeApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        fakeApi.failNextCreatePickup(
            error = Error(
                code = "9510114",
                message = "Closing time must be later than or equal to the earliest allowable close time",
            ),
        )
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.LATEST_PICKUP_TIME_TOO_EARLY)
    }

    @Test
    fun `createPickup throws non serviceable area exception for UPS`() {
        val fakeApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        fakeApi.failNextCreatePickup(
            error = Error(
                code = UPS_NON_SERVICEABLE_AREA_ERROR_CODE,
                message = UPS_NON_SERVICEABLE_AREA_ERROR_MESSAGE,
            ),
        )
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("type")
            .isEqualTo(ShipmentPickupServiceException.ErrorType.PICKUP_NON_SERVICEABLE_AREA)

        fakeApi.failNextCreatePickup(
            error = Error(
                code = UPS_NON_SERVICEABLE_AREA_ERROR_CODE,
                message = UPS_NON_SERVICEABLE_AREA_ERROR_MESSAGE,
            ),
        )

        assertThatThrownBy {
            createPickup(request)
        }.isInstanceOf(ShipmentPickupServiceException::class.java)
            .extracting("localizedMessage")
            .extracting("localizationKey")
            .isEqualTo(UPS_NON_SERVICEABLE_AREA_LOCALIZATION_KEY)
    }

    @Test
    fun `createPickup creates a pickup successfully for FEDEX`() {
        shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                service = "FEDEX_GROUND",
            )
            dbShipment.token
        }
        val request = createPickupRequest(brandOrderToken, shipmentToken, FEDEX)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = createPickup(request)
        with(response.pickupInfo!!) {
            assertThat(vendorPickupId).isNotNull()
            assertThat(pickupCost).isEqualToUSD(5_43L)
            assertThat(scheduledPickupToken).isNotNull()
        }
    }

    @Test
    fun `createPickup throw exception for FEDEX`() {
        shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                service = "FEDEX_GROUND",
            )
            dbShipment.token
        }

        val fakeApi = fedExServiceApis[FedExServiceAccount.FEDEX_USA] as FakeFedExServiceApi
        val errorMessage = "Error message from FedEx"
        fakeApi.failNextCreatePickup(
            error = FedExErrorResponse.Error(
                message = errorMessage,
            ),
        )
        val request = createPickupRequest(brandOrderToken, shipmentToken, FEDEX)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isBadRequest(errorMessage)
    }

    @Test
    fun `createPickup creates a pickup successfully for DHL`() {
        val netherLandPickupAddress = pickupAddress.copy(token = addressToken.id, country = "NLD")
        val request = createPickupRequest(brandOrderToken, shipmentToken, DHLEXPRESS, netherLandPickupAddress)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = createPickup(request)
        with(response.pickupInfo!!) {
            assertThat(vendorPickupId).isNotNull()
            assertThat(pickupCost).isEqualToUSD(0L)
            assertThat(scheduledPickupToken).isNotNull()
        }
    }

    @Test
    fun `verifyBrandOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to create pickup`() {
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        assertThatThrownBy {
            createPickup(request)
        }.isForbidden()
    }

    @Test
    fun `verifyBrandOwnership allow employee with BUY_SHIPPING_RATE capability to create pickup`() {
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val response = createPickup(request)

        with(response.pickupInfo!!) {
            assertThat(vendorPickupId).isNotNull()
            assertThat(pickupCost).isEqualToGBP(1_00L)
            assertThat(scheduledPickupToken).isNotNull()
        }
    }

    @Test
    fun `verifyBrandOwnership throws unauthorized when no session data`() {
        val request = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        assertThatThrownBy {
            createPickup(request)
        }.isUnauthorized()
    }

    @Test
    fun `verifyOrderOwnership throws unauthorized when brand order not found`() {
        val nonExistentBrandOrderToken = Token.generate<BRAND_ORDER>()
        val request = createPickupRequest(nonExistentBrandOrderToken, shipmentToken, UPS)

        assertThatThrownBy {
            createPickup(request)
        }.isUnauthorized()
    }

    @Test
    fun `createPickup rejects a brand token the caller does not own`() {
        val otherBrandToken = shippingBrandSeeder.create()
        val otherBrandShipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, brandOwnerToken = otherBrandToken).token
        }
        val request = createPickupRequest(brandOrderToken, otherBrandShipmentToken, UPS)
            .copy(brandToken = otherBrandToken.id)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isForbidden()

        assertNoPickupCreatedFor(otherBrandShipmentToken)
    }

    @Test
    fun `createPickup rejects a shipment owned by another brand`() {
        val otherBrandToken = shippingBrandSeeder.create()
        val otherBrandShipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, brandOwnerToken = otherBrandToken).token
        }
        val request = createPickupRequest(brandOrderToken, otherBrandShipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isUnauthorized()

        assertNoPickupCreatedFor(otherBrandShipmentToken)
    }

    @Test
    fun `createPickup rejects a shipment without an owner`() {
        val unownedShipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session).token
        }
        val request = createPickupRequest(brandOrderToken, unownedShipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            createPickup(request)
        }.isUnauthorized()

        assertNoPickupCreatedFor(unownedShipmentToken)
    }

    fun createPickupRequest(
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentToken: Token<TokenType.SHIPMENT>,
        pickupCarrier: ShipmentPickupCarrier,
        shipmentPickupAddress: Address? = null,
    ): CreatePickupRpcRequest {
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = clock.currentDateTime().plusDays(1).millis,
            latestPickupAtTime = clock.currentDateTime().plusDays(1).plusHours(2).millis,
            timezone = "Europe/London",
        )
        val pickupAddress = shipmentPickupAddress ?: pickupAddress.copy(token = addressToken.id)
        return CreatePickupRpcRequest(
            brandOrderToken = brandOrderToken.id,
            brandToken = brandToken.id,
            shipmentTokens = listOf(shipmentToken.id),
            pickupAddress = pickupAddress,
            pickupCarrier = pickupCarrier,
            pickupLocation = pickupLocation.copy(pickupAddress = pickupAddress),
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            customsValue = null,
            brandCurrency = "USD",
        )
    }

    private fun createPickup(request: CreatePickupRpcRequest): CreatePickupRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            createPickupRPCAction.CreatePickup(request)
        }

    private fun assertNoPickupCreatedFor(shipmentToken: Token<TokenType.SHIPMENT>) {
        val upsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        assertThat(upsApi.lastCreatePickupRequest).isNull()
        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickupShipments = ScheduledPickupShipmentQueries
                .findByShipmentTokensAndState(session, listOf(shipmentToken), SCHEDULED)
            assertThat(dbScheduledPickupShipments).isEmpty()
        }
    }

    private fun createUpsDapShipment(): Token<TokenType.SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                provider = ShipmentCarrier.UPS_DAP,
            ).token
        }
    }
}
