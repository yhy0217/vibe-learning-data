package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.UpdateRequestedShipDateRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.toCartItemForUpdate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.carts.UpdateCartRequestV2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SimpleCartShippingActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var updateRequestedShipDateAction: UpdateRequestedShipDateAction

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `update requested ship date`() {
        val retailer = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val p1option1 = testSetupHelper.createProductOption(productToken = product1.token)
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p2option1 = testSetupHelper.createProductOption(productToken = product2.token)
        val brand3 = testSetupHelper.createBrand()

        val cart = retailer.updateCart(
            UpdateCartRequestV2(
                items = listOf(p1option1.toCartItemForUpdate(3), p2option1.toCartItemForUpdate(6)),
                requestedShipDates = mapOf(
                    brand1.token.id to clock.currentDateTime().plusDays(15).millis,
                    brand2.token.id to clock.currentDateTime().plusDays(17).millis,
                ),
            ),
        )

        assertThat(
            retailer.getLeanCart().cart!!.requestedShipDates,
        ).isEqualTo(
            mapOf(
                brand1.token.id to clock.currentDateTime().plusDays(15).millis,
                brand2.token.id to clock.currentDateTime().plusDays(17).millis,
            ),
        )

        updateRequestedShipDateAction.UpdateRequestedShipDate(
            UpdateRequestedShipDateRequest(
                token = cart.token,
                brandToken = brand1.token.id,
                requestedShipDate = clock.currentDateTime().plusDays(18).millis,
            ),
        )

        updateRequestedShipDateAction.UpdateRequestedShipDate(
            UpdateRequestedShipDateRequest(
                token = cart.token,
                brandToken = brand2.token.id,
                requestedShipDate = null,
            ),
        )

        updateRequestedShipDateAction.UpdateRequestedShipDate(
            UpdateRequestedShipDateRequest(
                token = cart.token,
                brandToken = brand3.token.id,
                requestedShipDate = clock.currentDateTime().plusDays(20).millis,
            ),
        )

        assertThat(
            retailer.getLeanCart().cart!!.requestedShipDates,
        ).isEqualTo(
            mapOf(
                brand1.token.id to clock.currentDateTime().plusDays(18).millis,
                brand3.token.id to clock.currentDateTime().plusDays(20).millis,
            ),
        )
    }
}
