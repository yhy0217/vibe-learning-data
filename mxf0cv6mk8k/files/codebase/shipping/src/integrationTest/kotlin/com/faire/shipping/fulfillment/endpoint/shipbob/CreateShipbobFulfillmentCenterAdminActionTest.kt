package com.faire.shipping.fulfillment.endpoint.shipbob

import com.faire.address.FakeInternalAddressServiceApi
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.authentication.FaireAuthModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterRequest
import com.faire.shipping.proto.CreateShipbobFulfillmentCenterResponse
import com.faire.shipping.proto.FulfillmentVendor
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CREATE_SHIPBOB_FULFILLMENT_CENTER_PATH =
    "/api/v3/shipping/admin/fulfillment/shipbob-fulfillment-centers"
private const val SHIPBOB_FULFILLMENT_CENTER_ID = "81"
private const val FULFILLMENT_CENTER_NAME = "US (IL) Midwest Hub 1"

private val FULFILLMENT_CENTER_ADDRESS = Address(
    name = FULFILLMENT_CENTER_NAME,
    address1 = "400 Smoke Tree Plaza",
    city = "North Aurora",
    state = "IL",
    postalCode = "60542",
    country = "USA",
)

private val CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST = CreateShipbobFulfillmentCenterRequest(
    shipbobFulfillmentCenterId = SHIPBOB_FULFILLMENT_CENTER_ID,
    address = FULFILLMENT_CENTER_ADDRESS,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class CreateShipbobFulfillmentCenterAdminActionTest {
    @MiskTestModule
    private val module = CreateShipbobFulfillmentCenterTestModule()

    @Inject
    private lateinit var createShipbobFulfillmentCenterAdminAction: CreateShipbobFulfillmentCenterAdminAction

    @Inject
    private lateinit var internalAddressServiceApi: FakeInternalAddressServiceApi

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `createShipbobFulfillmentCenter creates a ShipBob fulfillment center with its address`() {
        val response = createShipbobFulfillmentCenter(CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST)

        assertResponseMatchesStoredFulfillmentCenter(response = response, expectedCreated = true)
        assertThat(internalAddressServiceApi.createAddressRequests).hasSize(1)
    }

    @Test
    fun `createShipbobFulfillmentCenter returns the existing fulfillment center for a repeated ShipBob id`() {
        val firstResponse = createShipbobFulfillmentCenter(CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST)
        val secondResponse = createShipbobFulfillmentCenter(
            CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST.copy(
                address = FULFILLMENT_CENTER_ADDRESS.copy(name = "Renamed Hub"),
            ),
        )

        assertThat(secondResponse.fulfillmentCenterToken).isEqualTo(firstResponse.fulfillmentCenterToken)
        assertThat(internalAddressServiceApi.createAddressRequests).hasSize(1)
        assertResponseMatchesStoredFulfillmentCenter(response = secondResponse, expectedCreated = false)
    }

    @Test
    fun `createShipbobFulfillmentCenter rejects an address that fails address proto validation`() {
        signInAsAdminWithCapability(CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS)

        assertPostIsRejectedWithStatus(
            expectedStatusCode = 400,
            request = CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST.copy(
                address = FULFILLMENT_CENTER_ADDRESS.copy(country = "US"),
            ),
        )
    }

    @Test
    fun `createShipbobFulfillmentCenter is unauthorized for callers without the admin role`() {
        sessionDataProvider.remove()

        assertPostIsRejectedWithStatus(401)
    }

    @Test
    fun `createShipbobFulfillmentCenter is forbidden for admins without the required capability`() {
        signInAsAdminWithCapability(CapabilityEnum.DEFAULT_EMPLOYEE)

        assertPostIsRejectedWithStatus(403)
    }

    private fun createShipbobFulfillmentCenter(
        request: CreateShipbobFulfillmentCenterRequest,
    ): CreateShipbobFulfillmentCenterResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            createShipbobFulfillmentCenterAdminAction.createShipbobFulfillmentCenter(request)
        }
    }

    private fun signInAsAdminWithCapability(capability: CapabilityEnum) {
        val userToken = Token.generate<USER>()
        sessionDataProvider.setAdminUser(userToken)
        capabilitiesClient.setUserCapabilities(userToken, setOf(capability))
    }

    private fun assertPostIsRejectedWithStatus(
        expectedStatusCode: Int,
        request: CreateShipbobFulfillmentCenterRequest = CREATE_SHIPBOB_FULFILLMENT_CENTER_REQUEST,
    ) {
        endpointInvoker.post(
            path = CREATE_SHIPBOB_FULFILLMENT_CENTER_PATH,
            request = request,
            sessionHeaderValue = null,
        ).use { response ->
            assertThat(response.code).isEqualTo(expectedStatusCode)
        }
        assertThat(shipbobFulfillmentCenterExists()).isFalse()
    }

    private fun assertResponseMatchesStoredFulfillmentCenter(
        response: CreateShipbobFulfillmentCenterResponse,
        expectedCreated: Boolean,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentCenter = findShipbobFulfillmentCenter(session)!!
            assertThat(response).isEqualTo(
                CreateShipbobFulfillmentCenterResponse(
                    fulfillmentCenterToken = dbFulfillmentCenter.token.id,
                    addressToken = dbFulfillmentCenter.addressToken!!.id,
                    shipbobFulfillmentCenterId = SHIPBOB_FULFILLMENT_CENTER_ID,
                    displayName = FULFILLMENT_CENTER_NAME,
                    created = expectedCreated,
                ),
            )
        }
    }

    private fun shipbobFulfillmentCenterExists(): Boolean =
        transactor.callPrimaryReadOnly { session -> findShipbobFulfillmentCenter(session) != null }

    private fun findShipbobFulfillmentCenter(session: ReadSession): DbFulfillmentCenter? {
        return FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            externalFulfillmentCenterId = SHIPBOB_FULFILLMENT_CENTER_ID,
        )
    }
}

private class CreateShipbobFulfillmentCenterTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestShippingCrdbAppModule()).with(
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
            ),
        )
        install(FaireAuthModule())
    }
}
