package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbOrderItemTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class OrderItemEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicate order item`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val orderToken = Token.generate<ORDER>()

        val newOrderItem = testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandOrderToken = brandOrderToken,
            orderToken = orderToken,
            state = OrderItem.State.SHIPPED,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrderItem = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addEq(orderItems.token, newOrderItem.token)
            }.uniqueResult()!!
            with(dbOrderItem) {
                assertThat(token).isEqualTo(newOrderItem.token)
                assertThat(brandOrderToken).isEqualTo(newOrderItem.brandOrderToken)
                assertThat(orderToken).isEqualTo(newOrderItem.orderToken)
                assertThat(productToken).isEqualTo(newOrderItem.productToken)
                assertThat(productOptionToken).isEqualTo(newOrderItem.productOptionToken)
                assertThat(productCollectionToken).isNull()
                assertThat(quantity).isEqualTo(newOrderItem.quantity)
                assertThat(state).isEqualTo(OrderItem.State.SHIPPED)
                assertThat(type).isEqualTo(OrderItem.Type.PRODUCT)
            }
        }

        // update order item
        testSetupHelper.updateOrderItemEvent(newOrderItem.token) { it.copy(quantity = 20) }

        transactor.callPrimaryReadOnly { session ->
            val dbOrderItem = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addEq(orderItems.token, newOrderItem.token)
            }.uniqueResult()!!
            with(dbOrderItem) {
                assertThat(token).isEqualTo(newOrderItem.token)
                assertThat(brandOrderToken).isEqualTo(newOrderItem.brandOrderToken)
                assertThat(orderToken).isEqualTo(newOrderItem.orderToken)
                assertThat(productToken).isEqualTo(newOrderItem.productToken)
                assertThat(productOptionToken).isEqualTo(newOrderItem.productOptionToken)
                assertThat(productCollectionToken).isNull()
                assertThat(quantity).isEqualTo(20)
                assertThat(state).isEqualTo(newOrderItem.state)
                assertThat(type).isEqualTo(OrderItem.Type.PRODUCT)
            }
        }

        // an event serialized before orderToken was published must not clear the replicated link
        testSetupHelper.updateOrderItemEvent(newOrderItem.token) { it.copy(orderToken = null) }

        transactor.callPrimaryReadOnly { session ->
            val dbOrderItem = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addEq(orderItems.token, newOrderItem.token)
            }.uniqueResult()!!
            assertThat(dbOrderItem.orderToken).isEqualTo(orderToken)
        }

        // item with unique token is replicated as separate entity
        val orderItem2 = testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            state = OrderItem.State.SHIPPED,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbOrderItems = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addIn(orderItems.token, listOf(newOrderItem.token, orderItem2.token))
            }.list()
            assertThat(dbOrderItems).hasSize(2)
            assertThat(dbOrderItems.single { it.token == newOrderItem.token }).isNotNull()
            assertThat(dbOrderItems.single { it.token == orderItem2.token }).isNotNull()
        }
    }

    @Test
    fun `orderItem with no brandOrder is persisted`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val newOrderItem = testSetupHelper.createOrderItemEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            brandOrderToken = null,
            state = OrderItem.State.SHIPPED,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrderItem = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addEq(orderItems.token, newOrderItem.token)
            }.uniqueResult()!!
            with(dbOrderItem) {
                assertThat(token).isEqualTo(newOrderItem.token)
                assertThat(brandOrderToken).isNull()
                assertThat(productToken).isEqualTo(newOrderItem.productToken)
                assertThat(productOptionToken).isEqualTo(newOrderItem.productOptionToken)
                assertThat(productCollectionToken).isNull()
                assertThat(state).isEqualTo(OrderItem.State.SHIPPED)
                assertThat(type).isEqualTo(OrderItem.Type.PRODUCT)
            }
        }
    }

    @Test
    fun `replicates tester type and product collection token`() {
        val prepackToken = Token.generate<PREPACK>()
        val newOrderItem = testSetupHelper.createOrderItemEvent(
            retailerToken = Token.generate<RETAILER>(),
            brandToken = Token.generate<BRAND>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = OrderItem.State.SHIPPED,
            type = OrderItem.Type.TESTER,
            productCollectionToken = prepackToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbOrderItem = session.createYawnCriteria(DbOrderItemTable) { orderItems ->
                addEq(orderItems.token, newOrderItem.token)
            }.uniqueResult()!!
            with(dbOrderItem) {
                assertThat(type).isEqualTo(OrderItem.Type.TESTER)
                assertThat(productCollectionToken).isEqualTo(prepackToken)
            }
        }
    }
}
