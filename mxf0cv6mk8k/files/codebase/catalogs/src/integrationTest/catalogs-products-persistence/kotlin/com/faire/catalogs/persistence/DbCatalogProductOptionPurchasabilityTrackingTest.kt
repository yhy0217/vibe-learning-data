package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTrackingTable
import com.faire.catalogs.products.ProductOptionPurchasabilityTrackingEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class DbCatalogProductOptionPurchasabilityTrackingTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbCatalogProductOptionPurchasabilityTracking.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `creating and updating product option purchasability tracking publishes event correctly`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val becameUnpurchasableAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productOptionToken = productOptionToken,
                lastBecameUnpurchasableAt = becameUnpurchasableAt,
            )
        }

        val events = eventBus.takeEvents<ProductOptionPurchasabilityTrackingEvent>()
        assertThat(events).hasSize(1)

        with(events.single()) {
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(version).isEqualTo(0L)
            assertThat(lastBecameUnpurchasableAt).isEqualTo(becameUnpurchasableAt)
            assertThat(lastBecamePurchasableAt).isNull()
        }

        val becamePurchasableAt = becameUnpurchasableAt.plusHours(1)
        transactor.callPrimary { session ->
            val dbTracking = session.createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { table ->
                addEq(table.productOptionToken, productOptionToken)
            }.uniqueResult()!!

            dbTracking.markPurchasable(becamePurchasableAt)
        }

        val updateEvents = eventBus.takeEvents<ProductOptionPurchasabilityTrackingEvent>()
        assertThat(updateEvents).hasSize(1)

        with(updateEvents.single()) {
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(version).isEqualTo(1L)
            assertThat(lastBecameUnpurchasableAt).isEqualTo(becameUnpurchasableAt)
            assertThat(lastBecamePurchasableAt).isEqualTo(becamePurchasableAt)
        }
    }
}
