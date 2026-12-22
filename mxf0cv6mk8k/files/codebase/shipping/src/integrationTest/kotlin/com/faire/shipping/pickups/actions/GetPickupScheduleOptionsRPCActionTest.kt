package com.faire.shipping.pickups.actions

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.api.isForbidden
import com.faire.api.isUnauthorized
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.proto.GetPickupScheduleOptionsRpcRequest
import com.faire.vendor.fedex.api.FakeFedExServiceApi
import com.faire.vendor.fedex.api.FedExServiceAccount
import com.faire.vendor.fedex.api.FedExServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetPickupScheduleOptionsRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var getPickupScheduleOptionsRPCAction: GetPickupScheduleOptionsRPCAction

    @Inject
    private lateinit var fedExServiceApis: Map<FedExServiceAccount, @JvmSuppressWildcards FedExServiceApi>

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        (fedExServiceApis[FedExServiceAccount.FEDEX_USA] as FakeFedExServiceApi).reset()
    }

    @Test
    fun `getPickupScheduleOptions for FEDEX returns the pickup options`() {
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)

        val response = getPickupScheduleOptionsRPCAction.GetPickupScheduleOptions(
            getPickupScheduleOptionsRequest(ShipmentPickupCarrier.FEDEX),
        )

        val scheduleOptions = response.scheduleOptions!!
        assertThat(scheduleOptions.isSupported).isTrue()
        assertThat(scheduleOptions.options.map { it.pickupDate }).containsExactly("2026-12-07")
    }

    @Test
    fun `getPickupScheduleOptions for a carrier without availability support is unsupported`() {
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)

        val response = getPickupScheduleOptionsRPCAction.GetPickupScheduleOptions(
            getPickupScheduleOptionsRequest(ShipmentPickupCarrier.UPS),
        )

        assertThat(response.scheduleOptions!!.isSupported).isFalse()
    }

    @Test
    fun `verifyBrandOwnership does not allow employee with only DEFAULT_EMPLOYEE capability to get pickup schedule options`() {
        shippingUserSessionTestFixture.setUpEmployeeUserSession()

        assertThatThrownBy {
            getPickupScheduleOptionsRPCAction.GetPickupScheduleOptions(
                getPickupScheduleOptionsRequest(ShipmentPickupCarrier.FEDEX),
            )
        }.isForbidden()
    }

    @Test
    fun `getPickupScheduleOptions requires a session`() {
        assertThatThrownBy {
            getPickupScheduleOptionsRPCAction.GetPickupScheduleOptions(
                getPickupScheduleOptionsRequest(ShipmentPickupCarrier.FEDEX),
            )
        }.isUnauthorized()
    }

    private fun getPickupScheduleOptionsRequest(pickupCarrier: ShipmentPickupCarrier): GetPickupScheduleOptionsRpcRequest =
        GetPickupScheduleOptionsRpcRequest(
            brandToken = brandToken.id,
            pickupAddress = USA_ADDRESS,
            pickupCarrier = pickupCarrier,
            pickupCarrierService = "FEDEX_EXPRESS_SAVER",
            destinationCountryCode = "US",
            dispatchDates = listOf("2026-12-07"),
        )
}
