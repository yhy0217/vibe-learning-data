package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isNotFound
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.proto.shipping.GetDefaultInboundShipmentFulfillmentCenterResponse
import com.faire.settings.FulfillmentSetting
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_FULFILLMENT_CENTER_ID = "81"
private const val OTHER_FULFILLMENT_CENTER_ID = "82"
private const val FULFILLMENT_CENTER_NAME = "US (IL) Midwest Hub 2"
private const val ADDRESS_LINE_1 = "1998 Melissa Lane"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class GetDefaultInboundShipmentFulfillmentCenterActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var getDefaultInboundShipmentFulfillmentCenterAction: GetDefaultInboundShipmentFulfillmentCenterAction

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            FulfillmentSetting.SHIPBOB_DEFAULT_INBOUND_FULFILLMENT_CENTER_ID,
            DEFAULT_FULFILLMENT_CENTER_ID,
        )
    }

    @Test
    fun `returns the default fulfillment center with its warehouse address`() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = OTHER_FULFILLMENT_CENTER_ID)
        val fulfillmentCenterToken = fulfillmentCenterDbSeeder.seed(
            externalFulfillmentCenterId = DEFAULT_FULFILLMENT_CENTER_ID,
            displayName = FULFILLMENT_CENTER_NAME,
            addressToken = shippingAddressSeeder.create(name = FULFILLMENT_CENTER_NAME, address1 = ADDRESS_LINE_1),
        )

        with(getDefaultFulfillmentCenter().fulfillmentCenter!!) {
            assertThat(token).isEqualTo(fulfillmentCenterToken.id)
            assertThat(name).isEqualTo(FULFILLMENT_CENTER_NAME)
            assertThat(warehouseAddress!!.address1).isEqualTo(ADDRESS_LINE_1)
        }
    }

    @Test
    fun `returns not found when no fulfillment center matches the setting`() {
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = OTHER_FULFILLMENT_CENTER_ID)

        assertThatThrownBy { getDefaultFulfillmentCenter() }
            .isNotFound("No active default inbound fulfillment center is configured")
    }

    private fun getDefaultFulfillmentCenter(): GetDefaultInboundShipmentFulfillmentCenterResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            getDefaultInboundShipmentFulfillmentCenterAction.getDefaultFulfillmentCenter()
        }
}
