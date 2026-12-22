package com.faire.layout.replication

import com.faire.common.Token
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerBrandInsightTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.retailer.RetailerBrandInsight
import com.faire.retailers.RetailerBrandInsightEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBrandInsightEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `event is consumed correctly`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        val originalEvent = RetailerBrandInsightEvent(
            token = Token.generate(),
            retailerToken = retailer.token,
            brandToken = brand.token,
            type = RetailerBrandInsight.InsightType.NEW_PRODUCTS,
            content = "test",
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            availableAt = clock.currentDateTime().plusDays(10),
            expiresAt = clock.currentDateTime().plusDays(20),
            version = 1,
            deleted = false,
        )

        eventBus.simulatePublish(originalEvent)

        transactor.callReplicaReadOnly { session ->
            val entity = session.createYawnCriteria(DbRetailerBrandInsightTable) { row ->
                addEq(row.token, originalEvent.token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(this.retailerToken).isEqualTo(retailer.token)
                assertThat(this.brandToken).isEqualTo(brand.token)
                assertThat(type).isEqualTo(RetailerBrandInsight.InsightType.NEW_PRODUCTS)
                assertThat(content).isEqualTo("test")
                assertThat(sourceCreatedAt).isEqualTo(clock.currentDateTime())
                assertThat(sourceUpdatedAt).isEqualTo(clock.currentDateTime())
                assertThat(availableAt).isEqualTo(clock.currentDateTime().plusDays(10))
                assertThat(expiresAt).isEqualTo(clock.currentDateTime().plusDays(20))
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(deleted).isFalse()
            }
        }
    }
}
