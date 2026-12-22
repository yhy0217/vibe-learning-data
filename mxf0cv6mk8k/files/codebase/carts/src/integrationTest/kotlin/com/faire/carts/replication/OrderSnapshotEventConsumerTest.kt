package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.promocodes.rules.OrderHistoryChecker
import com.faire.proto.data.Order.Platform.RETAILER_APP_ANDROID
import com.faire.proto.data.Order.Platform.WEB
import com.faire.proto.data.Order.State.CANCELED
import com.faire.proto.data.Order.State.FAILED
import com.faire.proto.data.Order.State.VALIDATING
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class OrderSnapshotEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var orderHistoryChecker: OrderHistoryChecker

    @Test
    fun `is first non canceled order`() {
        val retailerToken = Token.generate<RETAILER>()

        assertThat(orderHistoryChecker.isFirstNonCanceledOrder(retailerToken)).isTrue()

        testSetupHelper.createOrderSnapshot(retailerToken, state = CANCELED)
        testSetupHelper.createOrderSnapshot(retailerToken, state = FAILED)

        assertThat(orderHistoryChecker.isFirstNonCanceledOrder(retailerToken)).isTrue()

        testSetupHelper.createOrderSnapshot(retailerToken)

        assertThat(orderHistoryChecker.isFirstNonCanceledOrder(retailerToken)).isFalse()
    }

    @Test
    fun `has placed first app order`() {
        val retailerToken = Token.generate<RETAILER>()

        assertThat(orderHistoryChecker.hasPlacedFirstAppOrder(retailerToken)).isFalse()

        testSetupHelper.createOrderSnapshot(retailerToken)
        testSetupHelper.createOrderSnapshot(retailerToken, state = VALIDATING)
        testSetupHelper.createOrderSnapshot(retailerToken, state = CANCELED)
        testSetupHelper.createOrderSnapshot(retailerToken, platform = WEB)

        assertThat(orderHistoryChecker.hasPlacedFirstAppOrder(retailerToken)).isFalse()

        testSetupHelper.createOrderSnapshot(retailerToken, platform = RETAILER_APP_ANDROID)
    }
}
