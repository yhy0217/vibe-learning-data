package com.faire.layout.replication

import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerBrandVisitTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerBrandVisitEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBrandVisitEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `events are consumed`() {
        eventBus.simulatePublish(
            RetailerBrandVisitEvent(
                retailerToken = "r_1".toToken(),
                brandToken = "b_1".toToken(),
                visitedAt = clock.currentDateTime(),
            ),
        )

        // Test the update/insert logic in the batched consumer
        eventBus.simulatePublishBatch(
            listOf(
                RetailerBrandVisitEvent(
                    retailerToken = "r_1".toToken(),
                    brandToken = "b_1".toToken(),
                    visitedAt = clock.currentDateTime().minusMinutes(1),
                ),
                RetailerBrandVisitEvent(
                    retailerToken = "r_1".toToken(),
                    brandToken = "b_1".toToken(),
                    visitedAt = clock.currentDateTime().plusHours(1),
                ),
                RetailerBrandVisitEvent(
                    retailerToken = "r_1".toToken(),
                    brandToken = "b_2".toToken(),
                    visitedAt = clock.currentDateTime().minusSeconds(1),
                ),
                RetailerBrandVisitEvent(
                    retailerToken = "r_1".toToken(),
                    brandToken = "b_2".toToken(),
                    visitedAt = clock.currentDateTime(),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val entities = session.createYawnCriteria(DbRetailerBrandVisitTable) { row ->
                addEq(row.cid.retailerToken, "r_1".toToken())
            }.list()

            assertThat(entities).allSatisfy { assertThat(it.lastDismissedAt).isNull() }

            val results = entities.associate { it.cid.brandToken to it.lastVisitedAt }
            assertThat(results).hasSize(2)
            assertThat(results.get("b_1".toToken())).isEqualTo(clock.currentDateTime().plusHours(1))
            assertThat(results.get("b_2".toToken())).isEqualTo(clock.currentDateTime())
        }
    }
}
