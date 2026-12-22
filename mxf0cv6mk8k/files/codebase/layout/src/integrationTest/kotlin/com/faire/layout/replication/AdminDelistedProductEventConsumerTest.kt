package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.layout.persistence.DbAdminDelistedProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_DELISTING)
@DisableInjectorCache
internal class AdminDelistedProductEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `delisting a product marks it delisted, relisting clears it`() {
        val productToken = Token.generate<PRODUCT>()
        val delistedAt = clock.currentDateTime()
        val delistEvent = createEvent(productToken = productToken, delistedAt = delistedAt)

        eventBus.simulatePublish(delistEvent)

        transactor.callPrimaryReadOnly { session ->
            assertThat(AdminDelistedProductQueries.isProductDelisted(session, productToken)).isTrue()
        }

        eventBus.simulatePublish(delistEvent.copy(version = 1L, relistedAt = delistedAt.plusDays(2)))

        transactor.callPrimaryReadOnly { session ->
            assertThat(AdminDelistedProductQueries.isProductDelisted(session, productToken)).isFalse()
        }
    }

    @Test
    fun `unknown product is not delisted`() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(AdminDelistedProductQueries.isProductDelisted(session, Token.generate())).isFalse()
        }
    }

    @Test
    fun `same product delisted at different times creates separate records`() {
        fun numRecords(): Long {
            return transactor.callPrimaryReadOnly { session ->
                session.withoutIndexChecking {
                    createYawnCriteria(DbAdminDelistedProductTable).rowCount()
                }
            }
        }

        val productToken = Token.generate<PRODUCT>()
        val delistedAt = clock.currentDateTime()
        val firstDelisting = createEvent(productToken = productToken, delistedAt = delistedAt)
        val secondDelisting = createEvent(productToken = productToken, delistedAt = delistedAt.plusDays(5))

        assertThat(numRecords()).isEqualTo(0L)
        eventBus.simulatePublish(firstDelisting)
        assertThat(numRecords()).isEqualTo(1L)
        eventBus.simulatePublish(secondDelisting)
        assertThat(numRecords()).isEqualTo(2L)
    }

    private fun createEvent(
        productToken: Token<PRODUCT>,
        delistedAt: DateTime,
    ): AdminDelistedProductEvent {
        return AdminDelistedProductEvent(
            version = 0L,
            brandToken = Token.generate(),
            productToken = productToken,
            delistedAt = delistedAt,
            relistedAt = null,
            delistReason = MISPRICED_RESOLD_PRODUCT,
            delistComment = null,
            relistComment = null,
            delistedByUserToken = Token.generate(),
            relistedByUserToken = null,
            reportingPartyToken = null,
        )
    }
}
