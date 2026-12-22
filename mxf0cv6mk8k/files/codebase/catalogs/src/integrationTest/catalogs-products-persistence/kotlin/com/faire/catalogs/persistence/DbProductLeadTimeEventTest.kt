package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DbProductLeadTimeEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbProductLeadTime.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `publishes event on create`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }

        val events = eventBus.takeEvents<ProductLeadTimeEvent>()
        assertThat(events).hasSize(1)

        with(events.single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(7L)
            assertThat(version).isEqualTo(0L)
            assertThat(shardingKey()).isEqualTo(productToken.id)
        }
    }

    @Test
    fun `publishes event on update`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }

        eventBus.takeEvents<ProductLeadTimeEvent>()

        transactor.callPrimary { session ->
            val dbProductLeadTime = ProductLeadTimeQueries.findByProductToken(session, productToken)!!
            dbProductLeadTime.updateBounds(
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = 10L,
            )
            session.update(dbProductLeadTime)
        }

        val updateEvents = eventBus.takeEvents<ProductLeadTimeEvent>()
        assertThat(updateEvents).hasSize(1)

        with(updateEvents.single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
            assertThat(version).isEqualTo(1L)
            assertThat(shardingKey()).isEqualTo(productToken.id)
        }
    }

    @Test
    fun `publishes delete event with deleted flag and preserved bounds on soft delete`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 2L,
                upperBoundLeadTimeDays = 4L,
            )
        }

        eventBus.takeEvents<ProductLeadTimeEvent>()

        transactor.callPrimary { session ->
            val dbProductLeadTime = ProductLeadTimeQueries.findByProductToken(session, productToken)!!
            dbProductLeadTime.delete()
            session.update(dbProductLeadTime)
        }

        val deleteEvents = eventBus.takeEvents<ProductLeadTimeEvent>()
        assertThat(deleteEvents).hasSize(1)

        with(deleteEvents.single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(deleted).isTrue()
            assertThat(lowerBoundLeadTimeDays).isEqualTo(2L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(4L)
            assertThat(version).isEqualTo(1L)
            assertThat(shardingKey()).isEqualTo(productToken.id)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductLeadTimeQueries.findByProductToken(session, productToken)).isNull()

            val deletedLeadTime = ProductLeadTimeQueries.findByProductToken(
                session = session,
                productToken = productToken,
                includeDeleted = true,
            )!!
            assertThat(deletedLeadTime.deleted).isTrue()
        }
    }
}
