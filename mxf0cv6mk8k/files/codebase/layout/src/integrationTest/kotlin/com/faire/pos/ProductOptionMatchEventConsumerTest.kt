package com.faire.pos

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.ProductOptionMatchEvent
import com.faire.shop_integration.ProductOptionMatchEvent.LinkStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class ProductOptionMatchEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create and update product option match`() {
        val baseEvent = createEvent()

        eventBus.simulatePublish(baseEvent)

        transactor.callPrimaryReadOnly { session ->
            with(getSingleProductOptionMatch(session)) {
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
                assertThat(cid.retailerToken).isEqualTo(baseEvent.retailerToken)
                assertThat(cid.retailerPosLinkToken).isEqualTo(baseEvent.retailerPosLinkToken)
                assertThat(cid.productToken).isEqualTo(baseEvent.productToken)
                assertThat(cid.productOptionToken).isEqualTo(baseEvent.productOptionToken)
                assertThat(linkStatus).isEqualTo(LinkStatus.NOT_LINKED)
            }
        }

        eventBus.simulatePublish(baseEvent.copy(version = 1L, linkStatus = LinkStatus.LINKED))

        transactor.callPrimaryReadOnly { session ->
            with(getSingleProductOptionMatch(session)) {
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(linkStatus).isEqualTo(LinkStatus.LINKED)
            }
        }
    }

    @Test
    fun `same product option with different POS links creates separate records`() {
        fun numRecords(): Long {
            return transactor.callPrimaryReadOnly { session ->
                session.withoutIndexChecking {
                    createYawnCriteria(DbRetailerPosProductOptionMatchTable).rowCount()
                }
            }
        }

        val event1 = createEvent()
        val event2 = event1.copy(retailerPosLinkToken = Token.generate())

        assertThat(numRecords()).isEqualTo(0L)
        eventBus.simulatePublish(event1)
        assertThat(numRecords()).isEqualTo(1)
        eventBus.simulatePublish(event2)
        assertThat(numRecords()).isEqualTo(2)
    }

    @Test
    fun `events with different tokens are saved as unique records`() {
        fun numRecords(): Long {
            return transactor.callPrimaryReadOnly { session ->
                session.withoutIndexChecking {
                    createYawnCriteria(DbRetailerPosProductOptionMatchTable).rowCount()
                }
            }
        }

        val event1 = createEvent()
        val event2 = createEvent()

        assertThat(numRecords()).isEqualTo(0L)
        eventBus.simulatePublish(event1)
        assertThat(numRecords()).isEqualTo(1)
        eventBus.simulatePublish(event2)
        assertThat(numRecords()).isEqualTo(2)
        eventBus.simulatePublish(event2.copy(version = 1L, linkStatus = LinkStatus.LINKED))
        assertThat(numRecords()).isEqualTo(2)
    }

    private fun createEvent(): ProductOptionMatchEvent {
        return ProductOptionMatchEvent(
            version = 0L,
            retailerToken = Token.generate(),
            retailerPosLinkToken = Token.generate(),
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            linkStatus = LinkStatus.NOT_LINKED,
        )
    }

    private fun getSingleProductOptionMatch(session: ReadSession): DbRetailerPosProductOptionMatch {
        return session.withoutIndexChecking {
            createYawnCriteria(DbRetailerPosProductOptionMatchTable).uniqueResult()!!
        }
    }
}
