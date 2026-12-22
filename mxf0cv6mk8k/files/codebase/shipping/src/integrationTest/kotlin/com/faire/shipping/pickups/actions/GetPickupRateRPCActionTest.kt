package com.faire.shipping.pickups.actions

import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.proto.ups.UpsErrorResponse.Response.Error
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.proto.GetPickupRateRpcRequest
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsPickupsApiException
import com.faire.vendor.ups.api.UpsPickupsApiException.ErrorType.INVALID_PICKUP_ADDRESS
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetPickupRateRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var getPickupRateRPCAction: GetPickupRateRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var upsServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    private lateinit var brandToken: Token<BRAND>
    private val pickupLocation = ShipmentPickupLocation(
        pickupAddress = USA_ADDRESS,
        isResidence = false,
    )

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        upsServiceApis.values.filterIsInstance<FakeUpsServiceApi>().forEach { it.reset() }
    }

    @Test
    fun `getPickupRate for UPS returns pickup rate successfully`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = getPickupRateRPCAction.GetPickupRate(request)

        assertThat(response.pickupRate).isNotNull()
        assertThat(response.pickupRate?.pickupCost).isEqualToUSD(1_43L)
    }

    @Test
    fun `getPickupRate uses DAP UPS pickup service for USA`() {
        val regularUpsApi = upsServiceApis[UpsServiceAccount.UPS_USA] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        getPickupRateRPCAction.GetPickupRate(request)

        assertThat(regularUpsApi.lastGetPickupRateRequest).isNull()
        assertThat(upsDapApi.lastGetPickupRateRequest).isNotNull()
    }

    @Test
    fun `getPickupRate uses regular UPS service for Canada`() {
        val canadaUpsApi = upsServiceApis[UpsServiceAccount.UPS_CAN] as FakeUpsServiceApi
        val upsDapApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation.copy(pickupAddress = USA_ADDRESS.copy(country = "CAN")),
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        getPickupRateRPCAction.GetPickupRate(request)

        assertThat(canadaUpsApi.lastGetPickupRateRequest).isNotNull()
        assertThat(upsDapApi.lastGetPickupRateRequest).isNull()
    }

    @Test
    fun `getPickupRate for UPS throw exception when error`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )
        val fakeApi = upsServiceApis[UpsServiceAccount.UPS_DAP_MASTER] as FakeUpsServiceApi
        fakeApi.failNextGetPickup(
            error = Error(
                code = "9500503",
                message = "Invalid Pickup Address",
            ),
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        assertThatThrownBy {
            getPickupRateRPCAction.GetPickupRate(request)
        }.isInstanceOf(UpsPickupsApiException::class.java)
            .extracting("errorType")
            .isEqualTo(INVALID_PICKUP_ADDRESS)
    }

    @Test
    fun `getPickupRate for FEDEX returns pickup rate successfully`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.FEDEX,
            pickupCarrierService = "FEDEX_GROUND",
            pickupLocation = pickupLocation,
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = getPickupRateRPCAction.GetPickupRate(request)

        assertThat(response.pickupRate).isNotNull()
        assertThat(response.pickupRate?.pickupCost).isEqualToUSD(5_43L)
    }

    @Test
    fun `getPickupRate for DHL returns pickup rate successfully`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.DHLEXPRESS,
            pickupLocation = pickupLocation.copy(pickupAddress = NETHERLANDS_ADDRESS),
        )

        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        val response = getPickupRateRPCAction.GetPickupRate(request)

        assertThat(response.pickupRate).isNotNull()
        assertThat(response.pickupRate?.pickupCost).isEqualToUSD(0L)
    }

    @Test
    fun `verifyBrandOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to get pickup rate`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession()
        assertThatThrownBy {
            getPickupRateRPCAction.GetPickupRate(request)
        }.isForbidden()
    }

    @Test
    fun `verifyBrandOwnership allows employee with BUY_SHIPPING_RATE capability to get pickup rate`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )

        // Set up session data with employee capabilities
        shippingUserSessionTestFixture.setUpEmployeeUserSession(setOf(CapabilityEnum.BUY_SHIPPING_RATE))

        // When/Then: Request should succeed without throwing
        val response = getPickupRateRPCAction.GetPickupRate(request)
        assertThat(response.pickupRate).isNotNull()
    }

    @Test
    fun `verifyBrandOwnership throws unauthorized when no session data`() {
        val request = getPickupRateRequest(
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = pickupLocation,
        )

        // When/Then: Request should throw unauthorized
        assertThatThrownBy {
            getPickupRateRPCAction.GetPickupRate(request)
        }.isUnauthorized()
    }

    private fun getPickupRateRequest(
        pickupCarrier: ShipmentPickupCarrier,
        pickupCarrierService: String? = null,
        pickupLocation: ShipmentPickupLocation,
    ): GetPickupRateRpcRequest {
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = clock.currentDateTime().plusDays(1).millis,
            latestPickupAtTime = clock.currentDateTime().plusDays(1).plusHours(2).millis,
        )

        return GetPickupRateRpcRequest(
            brandToken = brandToken.id,
            pickupAddress = pickupLocation.pickupAddress!!,
            pickupCarrier = pickupCarrier,
            pickupCarrierService = pickupCarrierService,
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            brandCurrency = "USD",
        )
    }
}
