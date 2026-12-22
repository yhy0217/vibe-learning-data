package com.faire.pos

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.RetailerPosProductOptionInventoryEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class RetailerPosProductOptionInventoryEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create and update retailer pos product option inventory`() {
        val baseEvent = createEvent()

        eventBus.simulatePublish(baseEvent)

        transactor.callPrimaryReadOnly { session ->
            with(session.loadSingleDbRetailerPosProductOptionInventory()) {
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
                assertThat(cid.retailerToken).isEqualTo(baseEvent.retailerToken)
                assertThat(cid.productToken).isEqualTo(baseEvent.productToken)
                assertThat(cid.productOptionToken).isEqualTo(baseEvent.productOptionToken)
                assertThat(inventoryCount).isEqualTo(10)
            }
        }

        eventBus.simulatePublish(baseEvent.copy(version = 1L, inventoryCount = 20L))

        transactor.callPrimaryReadOnly { session ->
            with(session.loadSingleDbRetailerPosProductOptionInventory()) {
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(cid.retailerToken).isEqualTo(baseEvent.retailerToken)
                assertThat(cid.productToken).isEqualTo(baseEvent.productToken)
                assertThat(cid.productOptionToken).isEqualTo(baseEvent.productOptionToken)
                assertThat(inventoryCount).isEqualTo(20)
            }
        }

        eventBus.simulatePublish(baseEvent.copy(version = 2L, inventoryCount = null))

        transactor.callPrimaryReadOnly { session ->
            with(session.loadSingleDbRetailerPosProductOptionInventory()) {
                assertThat(version).isEqualTo(2)
                assertThat(sourceVersion).isEqualTo(2)
                assertThat(cid.retailerToken).isEqualTo(baseEvent.retailerToken)
                assertThat(cid.productToken).isEqualTo(baseEvent.productToken)
                assertThat(cid.productOptionToken).isEqualTo(baseEvent.productOptionToken)
                assertThat(inventoryCount).isNull()
            }
        }
    }

    @Test
    fun `events with different tokens are saved as unique records`() {
        fun numRecords(): Long {
            return transactor.callPrimaryReadOnly { session ->
                session.withoutIndexChecking { createYawnCriteria(DbRetailerPosProductOptionInventoryTable).rowCount() }
            }
        }

        val event1 = createEvent()
        val event2 = createEvent()

        assertThat(numRecords()).isEqualTo(0L)
        eventBus.simulatePublish(event1)
        assertThat(numRecords()).isEqualTo(1)
        eventBus.simulatePublish(event2)
        assertThat(numRecords()).isEqualTo(2)
        eventBus.simulatePublish(event2.copy(version = 1L, inventoryCount = 5L))
        assertThat(numRecords()).isEqualTo(2) // no new record created for update
    }

    private fun createEvent(): RetailerPosProductOptionInventoryEvent {
        return RetailerPosProductOptionInventoryEvent(
            version = 0L,
            retailerToken = Token.generate(),
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            inventoryCount = 10L,
        )
    }
}

@Suppress("MustHaveTypedSessionWithDbEntity")
private fun ReadSession.loadSingleDbRetailerPosProductOptionInventory(): DbRetailerPosProductOptionInventory {
    return withoutIndexChecking { createYawnCriteria(DbRetailerPosProductOptionInventoryTable).uniqueResult()!! }
}
