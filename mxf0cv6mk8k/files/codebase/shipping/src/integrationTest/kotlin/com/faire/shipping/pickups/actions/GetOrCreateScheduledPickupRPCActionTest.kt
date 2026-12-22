package com.faire.shipping.pickups.actions

import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.ScheduledPickup
import com.faire.proto.easypost.EasyPostAddress
import com.faire.shipments.ScheduledPickupEvent
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcRequest
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcResponse
import com.faire.vendor.easypost.FakeEasyPostFail
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val GROUND_DISPATCH_ERROR = "Unknown error returned by Ground dispatch system"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetOrCreateScheduledPickupRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var getOrCreateScheduledPickupRPCAction: GetOrCreateScheduledPickupRPCAction

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var gson: Gson

    private lateinit var retailerToken: Token<TokenType.RETAILER>
    private lateinit var addressToken: Token<TokenType.ADDRESS>
    private lateinit var shipmentToken: Token<TokenType.SHIPMENT>

    @BeforeEach
    fun setUp() {
        retailerToken = shippingRetailerSeeder.create()
        addressToken = shippingAddressSeeder.create()
        shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShippingShipmentFactory.create(
                session = session,
                easyPostShipmentId = "shp_test_12345",
            )
            dbShipment.token
        }
    }

    @Test
    fun `getOrCreateScheduledPickup creates a new pickup successfully`() {
        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )

        val response = getOrCreateScheduledPickup(request)
        assertThat(response.scheduledPickup).isNotNull()
        with(gson.fromJson<ScheduledPickupEvent>(response.scheduledPickupEventJson!!)) {
            assertThat(token.id).isEqualTo(response.scheduledPickup!!.token)
            assertThat(retailerToken).isEqualTo(this@GetOrCreateScheduledPickupRPCActionTest.retailerToken)
        }
    }

    @Test
    fun `getOrCreateScheduledPickup handles failed pickup creation`() {
        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        // Set up EasyPost to fail with JSON Ground dispatch error
        val jsonErrorResponse = """{"error":{"code":"PICKUP.BUY.FAILED","message":"Unable to process request. $GROUND_DISPATCH_ERROR","errors":[]}}"""
        easyPostServiceApi.enqueueResponse(
            endpoint = FakeEasyPostServiceApi.Companion.EasyPostEndpoints.CREATE_PICKUP,
            response = FakeEasyPostFail(
                status = 400,
                body = jsonErrorResponse,
            ),
        )

        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )

        val response = getOrCreateScheduledPickup(request)

        with(response.scheduledPickup!!) {
            val expectedMessage = "Pickup scheduling failed for this location. Please select another pickup date in the future"
            assertThat(apiResponse).contains(expectedMessage)
            assertThat(pickupStatus).isEqualTo(ScheduledPickup.PickupStatus.FAILED)

            // verify the response is valid JSON with enhanced_message field
            val jsonObject = JsonParser.parseString(apiResponse).asJsonObject
            assertThat(jsonObject.has("enhanced_message")).isTrue()
            assertThat(jsonObject.get("enhanced_message").asString).isEqualTo(expectedMessage)
        }
    }

    @Test
    fun `verifyRetailerOwnership allow employee with PROCESS_RETURNS capability to create a new pickup`() {
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.PROCESS_RETURNS))
        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )

        val response = getOrCreateScheduledPickup(request)
        assertThat(response.scheduledPickup).isNotNull()
    }

    @Test
    fun `verifyRetailerOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to create a new pickup`() {
        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )

        assertThatThrownBy {
            getOrCreateScheduledPickup(request)
        }.isForbidden()
    }

    @Test
    fun `verifyRetailerOwnership throw unauthorized when no session data`() {
        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )

        assertThatThrownBy {
            getOrCreateScheduledPickup(request)
        }.isUnauthorized()
    }

    @Test
    fun `getOrCreateScheduledPickup reuses the retailer's scheduled pickup at the same address and window`() {
        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val existingPickup = getOrCreatePickupFor(retailerToken)

        val reusedPickup = getOrCreatePickupFor(retailerToken)

        assertThat(reusedPickup.token).isNotEqualTo(existingPickup.token)
        assertThat(reusedPickup.easyPostId).isEqualTo(existingPickup.easyPostId)
        assertThat(reusedPickup.costCents).isEqualTo(0L)
    }

    @Test
    fun `getOrCreateScheduledPickup does not reuse another retailer's pickup at the same address and window`() {
        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val otherRetailerPickup = getOrCreatePickupFor(retailerToken)
        val requestingRetailerToken = shippingRetailerSeeder.create()
        shippingUserSessionTestFixture.setUpRetailerUserSession(requestingRetailerToken)

        val pickup = getOrCreatePickupFor(requestingRetailerToken)

        assertThat(pickup.easyPostId).isNotEqualTo(otherRetailerPickup.easyPostId)
        val pickupRetailerToken = transactor.callPrimaryReadOnly { session ->
            ScheduledPickupQueries.findByToken(session, pickup.token!!.toToken()).retailerToken
        }
        assertThat(pickupRetailerToken).isEqualTo(requestingRetailerToken)
    }

    private fun getOrCreatePickupFor(retailerToken: Token<TokenType.RETAILER>): ScheduledPickup {
        val request = GetOrCreateScheduledPickupRpcRequest(
            retailerToken = retailerToken.id,
            shipmentToken = shipmentToken.id,
            easyPostSenderAddress = EasyPostAddress(
                street1 = "123 Test St",
                city = "San Francisco",
                state = "CA",
                zip = "94103",
                country = "US",
            ),
            senderAddressToken = addressToken.id,
            earliestLocalPickupAt = "2024-12-20 09:00:00",
            latestLocalPickupAt = "2024-12-20 17:00:00",
        )
        return getOrCreateScheduledPickup(request).scheduledPickup!!
    }

    private fun getOrCreateScheduledPickup(
        request: GetOrCreateScheduledPickupRpcRequest,
    ): GetOrCreateScheduledPickupRpcResponse = actionScopedRequestInformationProvider.enteringActionScope {
        getOrCreateScheduledPickupRPCAction.GetOrCreateScheduledPickup(request)
    }
}
