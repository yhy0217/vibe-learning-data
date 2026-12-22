package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbProductOptionPurchasabilityTrackingTable
import com.faire.catalogs.products.createProductOptionPurchasabilityTracking
import com.faire.catalogs.products.updateProductOptionPurchasabilityTracking
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionPurchasabilityTrackingEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `replicates product option purchasability tracking events`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val unpurchasableTime = clock.currentDateTime()

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOptionToken,
            lastBecameUnpurchasableAt = unpurchasableTime,
            lastBecamePurchasableAt = null,
        )

        assertTracking(
            productOptionToken = productOptionToken,
            expectedSourceVersion = 1L,
            expectedVersion = 0L,
            expectedUnpurchasableAt = unpurchasableTime,
            expectedPurchasableAt = null,
        )

        val purchasableTime = unpurchasableTime.plusHours(1)
        serviceEventFixture.updateProductOptionPurchasabilityTracking(productOptionToken) { existingEvent ->
            existingEvent.copy(
                lastBecamePurchasableAt = purchasableTime,
            )
        }

        assertTracking(
            productOptionToken = productOptionToken,
            expectedSourceVersion = 2L,
            expectedVersion = 1L,
            expectedUnpurchasableAt = unpurchasableTime,
            expectedPurchasableAt = purchasableTime,
        )
    }

    private fun assertTracking(
        productOptionToken: Token<PRODUCT_OPTION>,
        expectedSourceVersion: Long,
        expectedVersion: Long,
        expectedUnpurchasableAt: DateTime,
        expectedPurchasableAt: DateTime?,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbTracking = session.createYawnCriteria(DbProductOptionPurchasabilityTrackingTable) { t ->
                addEq(t.productOptionToken, productOptionToken)
            }.uniqueResult()

            assertThat(dbTracking).isNotNull()
            with(dbTracking!!) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(version).isEqualTo(expectedVersion)
                assertThat(lastBecameUnpurchasableAt).isEqualTo(expectedUnpurchasableAt)
                assertThat(lastBecamePurchasableAt).isEqualTo(expectedPurchasableAt)
            }
        }
    }
}
