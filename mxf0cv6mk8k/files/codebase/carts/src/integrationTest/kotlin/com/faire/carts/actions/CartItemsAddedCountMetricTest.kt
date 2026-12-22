package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.metrics.BooleanMetricLabel
import com.faire.metrics.FakeMetricsClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemsAddedCountMetricTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `addOrIncrementCartItems records has_ordered false when the retailer has no orders`() {
        addItemToCart(retailerUserTesterFactory.create())

        assertItemsAddedCountRecorded(hasOrdered = false)
    }

    @Test
    fun `addOrIncrementCartItems records has_ordered true when the retailer has placed an order`() {
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { retailerEvent ->
            retailerEvent.copy(firstOrderAt = clock.currentDateTime())
        }

        addItemToCart(retailerUser)

        assertItemsAddedCountRecorded(hasOrdered = true)
    }

    private fun addItemToCart(retailerUser: RetailerUserTester) {
        val brandToken = testSetupHelper.createBrand().token
        val product = testSetupHelper.publishProduct(brandToken = brandToken)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brandToken.id,
                    productToken = product.token.id,
                    productOptionToken = productOption.token.id,
                    quantityIncrease = 1L,
                ),
            ),
        )
    }

    private fun assertItemsAddedCountRecorded(hasOrdered: Boolean) {
        assertThat(
            metricsClient.getCounterValueByIdentifier(
                name = LogMetadataKeys.CART_ITEMS_ADDED_TO_CART_COUNT,
                dimensions = listOf(BooleanMetricLabel("has_ordered", hasOrdered)),
            ),
        ).isEqualTo(1.0)
    }
}
