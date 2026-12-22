package com.faire.shipping.pickups.actions

import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.pickups.DbTestPickupSupportedPostalCode
import com.faire.shipping.proto.GetPickupAvailabilityRpcRequest
import com.faire.shipping.proto.GetPickupAvailabilityRpcResponse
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
internal class GetPickupAvailabilityRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestShippingAppModule(),
    )

    @Inject
    private lateinit var getPickupAvailabilityRPCAction: GetPickupAvailabilityRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerToken: Token<TokenType.RETAILER>

    @BeforeEach
    fun setUp() {
        retailerToken = shippingRetailerSeeder.create()
    }

    @Test
    fun `getPickupAvailability returns unavailable for unsupported postal code`() {
        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "99999",
        )

        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val response = getPickupAvailability(request)

        assertThat(response.isPostalCodeSupported).isFalse()
        assertThat(response.availablePickupDates).isEmpty()
        assertThat(response.upcomingPickupDates).isEmpty()
    }

    @Test
    fun `getPickupAvailability returns available dates for supported postal code`() {
        // Set up a supported postal code
        transactor.callPrimary { session ->
            DbTestPickupSupportedPostalCode.create(
                session = session,
                postalCode = "94103",
                provider = ShipmentCarrier.UPS,
            )
        }

        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "94103",
        )

        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val response = getPickupAvailability(request)

        assertThat(response.isPostalCodeSupported).isTrue()
        assertThat(response.availablePickupDates).containsExactly(
            "2016-01-04",
            "2016-01-05",
            "2016-01-06",
            "2016-01-07",
            "2016-01-08",
            "2016-01-11",
            "2016-01-12",
            "2016-01-13",
            "2016-01-14",
            "2016-01-15",
        )
    }

    @Test
    fun `getPickupAvailability returns available dates for supported Canadian postal code`() {
        transactor.callPrimary { session ->
            DbTestPickupSupportedPostalCode.create(
                session = session,
                postalCode = "L4J 7G7",
                provider = ShipmentCarrier.UPS,
            )
        }

        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "L4J 7G7",
        )

        shippingUserSessionTestFixture.setUpRetailerUserSession(retailerToken)
        val response = getPickupAvailability(request)

        assertThat(response.isPostalCodeSupported).isTrue()
        assertThat(response.availablePickupDates).containsExactly(
            "2016-01-04",
            "2016-01-05",
            "2016-01-06",
            "2016-01-07",
            "2016-01-08",
            "2016-01-11",
            "2016-01-12",
            "2016-01-13",
            "2016-01-14",
            "2016-01-15",
        )
    }

    @Test
    fun `verifyRetailerOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to get pickup availability`() {
        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "94103",
        )

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf())
        assertThatThrownBy {
            getPickupAvailability(request)
        }.isForbidden()
    }

    @Test
    fun `verifyRetailerOwnership allows employee with BUY_SHIPPING_RATE capability to get pickup availability`() {
        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "94103",
        )

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))
        val response = getPickupAvailability(request)
        assertThat(response).isNotNull()
    }

    @Test
    fun `verifyRetailerOwnership throws unauthorized when no session data`() {
        val request = GetPickupAvailabilityRpcRequest(
            retailerToken = retailerToken.id,
            carrier = ShipmentCarrier.UPS.name,
            postalCode = "94103",
        )

        assertThatThrownBy {
            getPickupAvailability(request)
        }.isUnauthorized()
    }

    private fun getPickupAvailability(request: GetPickupAvailabilityRpcRequest): GetPickupAvailabilityRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            getPickupAvailabilityRPCAction.GetPickupAvailability(request)
        }
}
