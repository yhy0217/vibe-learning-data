package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.PosLinkInventorySyncEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SQUARE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class PosLinkInventorySyncEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `first event inserts a replica row with the event version`() {
        val event = createEvent(version = 3L, completedAtMillis = 1_725_000_000_000L)

        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            val stored = session.createYawnCriteria(DbPosLinkInventorySyncStatusTable) { statuses ->
                addEq(statuses.cid.retailerToken, event.retailerToken)
            }.list().single()
            assertThat(stored.sourceVersion).isEqualTo(3L)
            assertThat(stored.posType).isEqualTo(SQUARE)
            assertThat(stored.inventorySyncCompletedAt).isEqualTo(DateTime(1_725_000_000_000L))
            assertThat(stored.cid.retailerToken).isEqualTo(event.retailerToken)
            assertThat(stored.cid.posLinkToken).isEqualTo(event.posLinkToken)
        }
    }

    @Test
    fun `older versions leave the replica unchanged`() {
        val event = createEvent(version = 5L, completedAtMillis = 1_725_000_000_000L)
        eventBus.simulatePublish(event)

        eventBus.simulatePublish(event.copy(version = 4L, inventorySyncCompletedAtMillis = 1_726_000_000_000L))

        transactor.callPrimaryReadOnly { session ->
            val stored = session.createYawnCriteria(DbPosLinkInventorySyncStatusTable) { statuses ->
                addEq(statuses.cid.retailerToken, event.retailerToken)
            }.list().single()
            assertThat(stored.sourceVersion).isEqualTo(5L)
            assertThat(stored.inventorySyncCompletedAt).isEqualTo(DateTime(1_725_000_000_000L))
        }
    }

    @Test
    fun `newer version updates completion time and source version`() {
        val event = createEvent(version = 5L, completedAtMillis = 1_725_000_000_000L)
        eventBus.simulatePublish(event)

        eventBus.simulatePublish(event.copy(version = 6L, inventorySyncCompletedAtMillis = 1_728_000_000_000L))

        transactor.callPrimaryReadOnly { session ->
            val stored = session.createYawnCriteria(DbPosLinkInventorySyncStatusTable) { statuses ->
                addEq(statuses.cid.retailerToken, event.retailerToken)
            }.list().single()
            assertThat(stored.sourceVersion).isEqualTo(6L)
            assertThat(stored.inventorySyncCompletedAt).isEqualTo(DateTime(1_728_000_000_000L))
        }
    }

    @Test
    fun `duplicate delivery of the same event leaves stored values unchanged`() {
        val event = createEvent(version = 2L, completedAtMillis = 1_725_000_000_000L)
        eventBus.simulatePublish(event)
        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            val stored = session.createYawnCriteria(DbPosLinkInventorySyncStatusTable) { statuses ->
                addEq(statuses.cid.retailerToken, event.retailerToken)
            }.list().single()
            assertThat(stored.sourceVersion).isEqualTo(2L)
            assertThat(stored.inventorySyncCompletedAt).isEqualTo(DateTime(1_725_000_000_000L))
        }
    }

    private fun createEvent(version: Long, completedAtMillis: Long): PosLinkInventorySyncEvent {
        return PosLinkInventorySyncEvent(
            version = version,
            posLinkToken = Token.generate<RETAILER_POS_RETAILER_LINK>(),
            retailerToken = Token.generate<RETAILER>(),
            posType = SQUARE,
            inventorySyncCompletedAtMillis = completedAtMillis,
        )
    }
}
