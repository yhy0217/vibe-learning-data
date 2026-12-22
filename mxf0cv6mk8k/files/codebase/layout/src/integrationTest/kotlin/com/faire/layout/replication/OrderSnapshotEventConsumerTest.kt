package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbOrderTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Order
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderSnapshotEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `syncing orders works correctly`() {
        val retailerToken = Token.generate<RETAILER>()
        val createdAt = clock.currentDateTime()
        val event = testSetupHelper.createOrder(
            retailerToken = retailerToken,
            state = Order.State.PROCESSING,
            platform = Order.Platform.WEB,
            createdAt = createdAt,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = session.createYawnCriteria(DbOrderTable) { orders ->
                addEq(orders.token, event.token)
            }.uniqueResult()!!

            with(dbOrder) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(state).isEqualTo(Order.State.PROCESSING)
                assertThat(platform).isEqualTo(Order.Platform.WEB)
                assertThat(sourceCreatedAt).isEqualTo(createdAt)
            }
        }
    }

    @Test
    fun `updating an order overwrites the replicated fields`() {
        val retailerToken = Token.generate<RETAILER>()
        val event = testSetupHelper.createOrder(
            retailerToken = retailerToken,
            state = Order.State.PROCESSING,
            platform = Order.Platform.WEB,
        )

        val updatedCreatedAt = clock.currentDateTime().plusDays(1)
        val updatedEvent = testSetupHelper.createOrder(
            retailerToken = retailerToken,
            orderToken = event.token,
            state = Order.State.CANCELED,
            platform = Order.Platform.RETAILER_APP_IOS,
            createdAt = updatedCreatedAt,
            version = event.version + 1,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = session.createYawnCriteria(DbOrderTable) { orders ->
                addEq(orders.token, event.token)
            }.uniqueResult()!!
            with(dbOrder) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(updatedEvent.retailerToken)
                assertThat(state).isEqualTo(Order.State.CANCELED)
                assertThat(platform).isEqualTo(Order.Platform.RETAILER_APP_IOS)
                assertThat(sourceCreatedAt).isEqualTo(updatedCreatedAt)
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }

    @Test
    fun `a snapshot without createdAt preserves the existing sourceCreatedAt`() {
        val retailerToken = Token.generate<RETAILER>()
        val createdAt = clock.currentDateTime()
        val event = testSetupHelper.createOrder(
            retailerToken = retailerToken,
            createdAt = createdAt,
        )

        testSetupHelper.createOrder(
            retailerToken = retailerToken,
            orderToken = event.token,
            createdAt = null,
            version = event.version + 1,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = session.createYawnCriteria(DbOrderTable) { orders ->
                addEq(orders.token, event.token)
            }.uniqueResult()!!
            assertThat(dbOrder.sourceCreatedAt).isEqualTo(createdAt)
        }
    }
}
