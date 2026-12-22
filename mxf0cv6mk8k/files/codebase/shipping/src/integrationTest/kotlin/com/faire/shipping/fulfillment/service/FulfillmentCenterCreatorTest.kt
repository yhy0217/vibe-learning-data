package com.faire.shipping.fulfillment.service

import com.faire.address.FakeInternalAddressServiceApi
import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobKnownReceivingFulfillmentCenters
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val INCOMPLETE_VENDOR_FULFILLMENT_CENTER = FulfillmentInboundShipmentFulfillmentCenterResponse(
    externalId = "999",
    name = "Missing Street Hub",
    address1 = null,
    address2 = null,
    city = "Aurora",
    country = "US",
    email = null,
    phoneNumber = null,
    state = "IL",
    timezone = "Central Standard Time",
    zipCode = "60506",
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCenterCreatorTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalAddressServiceApi: FakeInternalAddressServiceApi

    @Inject
    private lateinit var fulfillmentCenterCreator: FulfillmentCenterCreator

    @Test
    fun `does not create a fulfillment center when address create returns no token`() {
        internalAddressServiceApi.returnEmptyAddress = true
        val vendorFulfillmentCenter = ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.first()

        assertThatThrownBy {
            fulfillmentCenterCreator.createIfAbsent(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                vendorFulfillmentCenter = vendorFulfillmentCenter,
            )
        }.isIllegalStateException(
            "Cannot create fulfillment center ${vendorFulfillmentCenter.externalId}: address create returned no token",
        )

        assertThat(fulfillmentCenterExists(vendorFulfillmentCenter.externalId)).isFalse()
    }

    @Test
    fun `does not create a fulfillment center when the vendor address is incomplete`() {
        assertThatThrownBy {
            fulfillmentCenterCreator.createIfAbsent(
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                vendorFulfillmentCenter = INCOMPLETE_VENDOR_FULFILLMENT_CENTER,
            )
        }.isIllegalStateException(
            "Cannot create fulfillment center ${INCOMPLETE_VENDOR_FULFILLMENT_CENTER.externalId}: vendor address is incomplete",
        )

        assertThat(internalAddressServiceApi.createAddressRequests).isEmpty()
        assertThat(fulfillmentCenterExists(INCOMPLETE_VENDOR_FULFILLMENT_CENTER.externalId)).isFalse()
    }

    private fun fulfillmentCenterExists(externalFulfillmentCenterId: String): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalFulfillmentCenterId = externalFulfillmentCenterId,
            ) != null
        }
    }
}
