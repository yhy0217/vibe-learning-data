package com.faire.carts.replication

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.RetailerOrderTimestampQueries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART_CHECKOUT_IMPROVEMENT
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.retailers.RetailerOrderTimestampEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(CART_CHECKOUT_IMPROVEMENT)
internal class RetailerOrderTimestampEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `inserting throw errors`() {
        assertThatThrownBy {
            simulatePublishRetailerOrderTimestampEventAndAssertDb(
                expectedRetailerToken = Token.generate<RETAILER>(),
                expectedFirstConfirmedOrderAt = null,
                expectedFirstConfirmedMarketplaceOrderAt = null,
                expectedFirstFaireDirectOrderAt = null,
                expectedCreatedAt = clock.currentDateTime(),
                expectedUpdatedAt = clock.currentDateTime(),
                expectedVersion = 0,
            )
        }.isBadRequest(
            "At least one of firstConfirmedOrderAt, firstConfirmedMarketplaceOrderAt, or firstFaireDirectOrderAt is sent.",
        )
    }

    @Test
    fun `inserting works correctly`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedFirstConfirmedOrderAt = clock.currentDateTime().minusDays(1)
        val expectedFirstConfirmedMarketplaceOrderAt = clock.currentDateTime().minusDays(2)
        val expectedFirstFaireDirectOrderAt = clock.currentDateTime().minusDays(3)
        val expectedCreatedAt = clock.currentDateTime()

        simulatePublishRetailerOrderTimestampEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedFirstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
            expectedFirstConfirmedMarketplaceOrderAt = expectedFirstConfirmedMarketplaceOrderAt,
            expectedFirstFaireDirectOrderAt = expectedFirstFaireDirectOrderAt,
            expectedCreatedAt = expectedCreatedAt,
            expectedUpdatedAt = expectedCreatedAt,
            expectedVersion = 0,
        )

        val updatedFirstFaireDirectOrderAt = clock.currentDateTime().minusDays(10)

        clock.advance(1, TimeUnit.HOURS)

        simulatePublishRetailerOrderTimestampEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedFirstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
            expectedFirstConfirmedMarketplaceOrderAt = expectedFirstConfirmedMarketplaceOrderAt,
            expectedFirstFaireDirectOrderAt = updatedFirstFaireDirectOrderAt,
            expectedCreatedAt = expectedCreatedAt,
            expectedUpdatedAt = clock.currentDateTime(),
            expectedVersion = 1,
        )
    }

    @Test
    fun `updating works correctly`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedFirstConfirmedOrderAt = clock.currentDateTime().minusDays(1)
        val expectedFirstConfirmedMarketplaceOrderAt = clock.currentDateTime().minusDays(2)
        val expectedFirstFaireDirectOrderAt = clock.currentDateTime().minusDays(3)
        val expectedCreatedAt = clock.currentDateTime()

        simulatePublishRetailerOrderTimestampEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedFirstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
            expectedFirstConfirmedMarketplaceOrderAt = null,
            expectedFirstFaireDirectOrderAt = null,
            expectedCreatedAt = expectedCreatedAt,
            expectedUpdatedAt = expectedCreatedAt,
            expectedVersion = 0,
        )

        clock.advance(1, TimeUnit.HOURS)

        simulatePublishRetailerOrderTimestampEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedFirstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
            expectedFirstConfirmedMarketplaceOrderAt = expectedFirstConfirmedMarketplaceOrderAt,
            expectedFirstFaireDirectOrderAt = null,
            expectedCreatedAt = expectedCreatedAt,
            expectedUpdatedAt = clock.currentDateTime(),
            expectedVersion = 1,
        )

        clock.advance(1, TimeUnit.HOURS)

        simulatePublishRetailerOrderTimestampEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedFirstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
            expectedFirstConfirmedMarketplaceOrderAt = expectedFirstConfirmedMarketplaceOrderAt,
            expectedFirstFaireDirectOrderAt = expectedFirstFaireDirectOrderAt,
            expectedCreatedAt = expectedCreatedAt,
            expectedUpdatedAt = clock.currentDateTime(),
            expectedVersion = 2,
        )
    }

    private fun simulatePublishRetailerOrderTimestampEventAndAssertDb(
        expectedRetailerToken: Token<RETAILER>,
        expectedFirstConfirmedOrderAt: DateTime?,
        expectedFirstConfirmedMarketplaceOrderAt: DateTime?,
        expectedFirstFaireDirectOrderAt: DateTime?,
        expectedCreatedAt: DateTime = clock.currentDateTime(),
        expectedUpdatedAt: DateTime = clock.currentDateTime(),
        expectedVersion: Long,
    ) {
        eventBus.simulatePublish(
            RetailerOrderTimestampEvent(
                retailerToken = expectedRetailerToken,
                firstConfirmedOrderAt = expectedFirstConfirmedOrderAt,
                firstConfirmedMarketplaceOrderAt = expectedFirstConfirmedMarketplaceOrderAt,
                firstFaireDirectOrderAt = expectedFirstFaireDirectOrderAt,
                createdAt = expectedCreatedAt,
                updatedAt = expectedUpdatedAt,
                version = expectedVersion,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRetailerOrderTimestamp = RetailerOrderTimestampQueries.singleOrNullByRetailerToken(session, expectedRetailerToken)!!

            with(dbRetailerOrderTimestamp) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(firstConfirmedOrderAt).isEqualTo(expectedFirstConfirmedOrderAt)
                assertThat(firstConfirmedMarketplaceOrderAt).isEqualTo(expectedFirstConfirmedMarketplaceOrderAt)
                assertThat(firstFaireDirectOrderAt).isEqualTo(expectedFirstFaireDirectOrderAt)
                assertThat(createdAt).isEqualTo(expectedCreatedAt)
                assertThat(updatedAt).isEqualTo(expectedUpdatedAt)
                assertThat(version).isEqualTo(expectedVersion)
            }
        }
    }
}
