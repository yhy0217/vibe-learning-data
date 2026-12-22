package com.faire.shipping.pickups.actions

import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCarrier.FEDEX
import com.faire.proto.shipping.api.ShipmentPickupCarrier.UPS
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.ScheduledPickupEvent
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.pickups.ShipmentPickupCancelledEmailData
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.CancelPickupRpcRequest
import com.faire.shipping.proto.CancelPickupRpcResponse
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.CreatePickupRpcResponse
import com.faire.vendor.fedex.api.FakeFedExServiceApi
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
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
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CancelPickupRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var createPickupRPCAction: CreatePickupRPCAction

    @Inject
    private lateinit var cancelPickupRPCAction: CancelPickupRPCAction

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
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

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
    fun `cancelPickup successfully cancels a pickup for UPS`() {
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        val cancelResponse = cancelPickup(scheduledPickupToken)
        assertThat(cancelResponse.isSuccess).isTrue()
        with(gson.fromJson<ScheduledPickupEvent>(cancelResponse.scheduledPickupEventJson!!)) {
            assertThat(token.id).isEqualTo(scheduledPickupToken)
            assertThat(state).isEqualTo(PickupState.CANCELLED)
        }
        with(internalOutgoingEmailServiceApi.getLastSent(EmailTemplate.SHIPMENT_PICKUP_CANCELED)!!) {
            assertThat(toBrandToken).isEqualTo(brandToken.id)
            assertThat(gson.fromJson(data_, ShipmentPickupCancelledEmailData::class.java))
                .isEqualTo(
                    ShipmentPickupCancelledEmailData(
                        brandOrderToken = brandOrderToken.id,
                        scheduledPickupToken = scheduledPickupToken,
                    ),
                )
            assertThat(idempotenceToken).isEqualTo("SHIPMENT_PICKUP_CANCELED:$brandOrderToken:$scheduledPickupToken")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            with(dbScheduledPickup) {
                assertThat(state).isEqualTo(PickupState.CANCELLED)
                assertThat(scheduledPickupShipments).allMatch { it.state == PickupState.CANCELLED }
            }
        }
    }

    @Test
    fun `cancelPickup succeeds when the cancellation email fails`() {
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!
        internalOutgoingEmailServiceApi.failNextCreateAndSendEmail = true

        val cancelResponse = cancelPickup(scheduledPickupToken)

        assertThat(cancelResponse.isSuccess).isTrue()
        assertThat(internalOutgoingEmailServiceApi.getLastSent(EmailTemplate.SHIPMENT_PICKUP_CANCELED)).isNull()
        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            assertThat(dbScheduledPickup.state).isEqualTo(PickupState.CANCELLED)
        }
    }

    @Test
    fun `cancelPickup uses DAP UPS pickup service for UPS DAP shipment when DAP pickup setting is enabled`() {
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        shipmentToken = createUpsDapShipment()
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = createPickup(createRequest)
        val vendorPickupId = createResponse.pickupInfo!!.vendorPickupId!!
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        val cancelResponse = cancelPickup(scheduledPickupToken)

        assertThat(cancelResponse.isSuccess).isTrue()
        assertThat(regularUpsApi.lastCancelPickupReferenceNumber).isNull()
        assertThat(upsDapApi.lastCancelPickupReferenceNumber).isEqualTo(vendorPickupId)
    }

    @Test
    fun `cancelPickup throw an error for UPS`() {
        val earliestPickupAtTime = clock.currentDateTime().plusHours(2).millis
        val latestPickupAtTime = clock.currentDateTime().plusHours(4).millis
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = earliestPickupAtTime,
            latestPickupAtTime = latestPickupAtTime,
            timezone = "Europe/London",
        )

        // First create a pickup to cancel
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
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        assertThatThrownBy {
            cancelPickup(scheduledPickupToken)
        }.isInstanceOf(BadRequestException::class.java)
    }

    @Test
    fun `cancelPickup successfully cancels a pickup for FEDEX`() {
        shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                service = "FEDEX_GROUND",
            )
            dbShipment.token
        }
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, FEDEX)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        val cancelResponse = cancelPickup(scheduledPickupToken)
        assertThat(cancelResponse.isSuccess).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            with(dbScheduledPickup) {
                assertThat(state).isEqualTo(PickupState.CANCELLED)
                assertThat(scheduledPickupShipments).allMatch { it.state == PickupState.CANCELLED }
            }
        }
    }

    @Test
    fun `cancelPickup throw an error for FEDEX`() {
        shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
                service = "FEDEX_GROUND",
            )
            dbShipment.token
        }
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, FEDEX)

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        val fakeApi = fedExServiceApis[FedExServiceAccount.FEDEX_USA] as FakeFedExServiceApi
        val errorMessage = "Error message from FedEx"
        fakeApi.failNextCancelPickup(
            error = FedExErrorResponse.Error(
                message = errorMessage,
            ),
        )

        assertThatThrownBy {
            cancelPickup(scheduledPickupToken)
        }.isBadRequest(errorMessage)
    }

    @Test
    fun `verifyBrandOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to cancel pickup`() {
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        assertThatThrownBy {
            cancelPickup(scheduledPickupToken)
        }.isForbidden()
    }

    @Test
    fun `verifyBrandOwnership allow employee with BUY_SHIPPING_RATE capability to cancel pickup`() {
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        val cancelResponse = cancelPickup(scheduledPickupToken)
        assertThat(cancelResponse.isSuccess).isTrue()
    }

    @Test
    fun `verifyOrderOwnership throws unauthorized when brand order not found`() {
        val nonExistentBrandOrderToken = Token.generate<TokenType.BRAND_ORDER>()
        val createRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)

        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val createResponse = createPickup(createRequest)
        val scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!

        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        assertThatThrownBy {
            val cancelRequest = CancelPickupRpcRequest(
                brandOrderToken = nonExistentBrandOrderToken.id,
                brandToken = brandToken.id,
                shipmentTokens = listOf(shipmentToken.id),
                scheduledPickupToken = scheduledPickupToken,
                shouldCancelEntirePickup = true,
            )
            cancelPickup(cancelRequest)
        }.isUnauthorized()
    }

    @Test
    fun `cancelPickup rejects a brand token the caller does not own`() {
        val otherBrandPickup = createOtherBrandPickup()

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            cancelPickup(
                CancelPickupRpcRequest(
                    brandOrderToken = brandOrderToken.id,
                    brandToken = otherBrandPickup.brandToken.id,
                    shipmentTokens = listOf(otherBrandPickup.shipmentToken.id),
                    scheduledPickupToken = otherBrandPickup.scheduledPickupToken,
                    shouldCancelEntirePickup = true,
                ),
            )
        }.isForbidden()

        val upsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        assertThat(upsApi.lastCancelPickupReferenceNumber).isNull()
        assertPickupIsStillScheduled(otherBrandPickup.scheduledPickupToken)
    }

    @Test
    fun `cancelPickup rejects a pickup owned by another brand`() {
        val otherBrandPickup = createOtherBrandPickup()

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            cancelPickup(otherBrandPickup.scheduledPickupToken)
        }.isUnauthorized()

        val upsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        assertThat(upsApi.lastCancelPickupReferenceNumber).isNull()
        assertPickupIsStillScheduled(otherBrandPickup.scheduledPickupToken)
    }

    @Test
    fun `cancelPickup rejects a shipment owned by another brand`() {
        val otherBrandPickup = createOtherBrandPickup()

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val scheduledPickupToken = createPickup(createPickupRequest(brandOrderToken, shipmentToken, UPS))
            .pickupInfo!!
            .scheduledPickupToken!!

        assertThatThrownBy {
            cancelPickup(
                CancelPickupRpcRequest(
                    brandOrderToken = brandOrderToken.id,
                    brandToken = brandToken.id,
                    shipmentTokens = listOf(otherBrandPickup.shipmentToken.id),
                    scheduledPickupToken = scheduledPickupToken,
                    shouldCancelEntirePickup = true,
                ),
            )
        }.isUnauthorized()

        val upsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        assertThat(upsApi.lastCancelPickupReferenceNumber).isNull()
        assertThat(internalOutgoingEmailServiceApi.getLastSent(EmailTemplate.SHIPMENT_PICKUP_CANCELED)).isNull()
        assertPickupIsStillScheduled(scheduledPickupToken)
        assertPickupIsStillScheduled(otherBrandPickup.scheduledPickupToken)
    }

    @Test
    fun `partial cancelPickup cancels only the requested shipments of the pickup`() {
        val keptShipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, brandOwnerToken = brandToken).token
        }
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val pickupRequest = createPickupRequest(brandOrderToken, shipmentToken, UPS)
            .copy(shipmentTokens = listOf(shipmentToken.id, keptShipmentToken.id))
        val scheduledPickupToken = createPickup(pickupRequest).pickupInfo!!.scheduledPickupToken!!

        val cancelResponse = cancelPickup(
            CancelPickupRpcRequest(
                brandOrderToken = brandOrderToken.id,
                brandToken = brandToken.id,
                shipmentTokens = listOf(shipmentToken.id),
                scheduledPickupToken = scheduledPickupToken,
                shouldCancelEntirePickup = false,
            ),
        )

        assertThat(cancelResponse.isSuccess).isTrue()
        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            assertThat(dbScheduledPickup.state).isEqualTo(PickupState.SCHEDULED)
            assertThat(dbScheduledPickup.scheduledPickupShipments.associate { it.shipmentToken to it.state })
                .containsOnly(
                    entry(shipmentToken, PickupState.CANCELLED),
                    entry(keptShipmentToken, PickupState.SCHEDULED),
                )
            with(gson.fromJson<ScheduledPickupEvent>(cancelResponse.scheduledPickupEventJson!!)) {
                assertThat(token.id).isEqualTo(scheduledPickupToken)
                assertThat(state).isEqualTo(PickupState.SCHEDULED)
                assertThat(version).isEqualTo(dbScheduledPickup.version)
            }
        }
    }

    fun createPickupRequest(
        brandOrderToken: Token<TokenType.BRAND_ORDER>,
        shipmentToken: Token<TokenType.SHIPMENT>,
        pickupCarrier: ShipmentPickupCarrier,
        shipmentPickupAddress: Address? = null,
        brandToken: Token<TokenType.BRAND> = this.brandToken,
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

    private fun cancelPickup(
        scheduledPickupToken: String,
    ): CancelPickupRpcResponse {
        val cancelRequest = CancelPickupRpcRequest(
            brandOrderToken = brandOrderToken.id,
            brandToken = brandToken.id,
            shipmentTokens = listOf(shipmentToken.id),
            scheduledPickupToken = scheduledPickupToken,
            shouldCancelEntirePickup = true,
        )
        return cancelPickup(cancelRequest)
    }

    private fun cancelPickup(request: CancelPickupRpcRequest): CancelPickupRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            cancelPickupRPCAction.CancelPickup(request)
        }

    private fun createPickup(request: CreatePickupRpcRequest): CreatePickupRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            createPickupRPCAction.CreatePickup(request)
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

    private fun createOtherBrandPickup(): OtherBrandPickup {
        val otherBrandToken = shippingBrandSeeder.create()
        val otherBrandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = otherBrandToken,
        )
        val otherShipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, brandOwnerToken = otherBrandToken).token
        }

        shippingUserSessionTestFixture.setUpBrandUserSession(otherBrandToken)
        val createResponse = createPickup(
            createPickupRequest(otherBrandOrderToken, otherShipmentToken, UPS, brandToken = otherBrandToken),
        )
        return OtherBrandPickup(
            brandToken = otherBrandToken,
            shipmentToken = otherShipmentToken,
            scheduledPickupToken = createResponse.pickupInfo!!.scheduledPickupToken!!,
        )
    }

    private fun assertPickupIsStillScheduled(scheduledPickupToken: String) {
        transactor.callPrimaryReadOnly { session ->
            with(ScheduledPickupQueries.findByToken(session, scheduledPickupToken)) {
                assertThat(state).isEqualTo(PickupState.SCHEDULED)
                assertThat(scheduledPickupShipments.map { it.state }).containsOnly(PickupState.SCHEDULED)
            }
        }
    }

    private data class OtherBrandPickup(
        val brandToken: Token<TokenType.BRAND>,
        val shipmentToken: Token<TokenType.SHIPMENT>,
        val scheduledPickupToken: String,
    )
}
