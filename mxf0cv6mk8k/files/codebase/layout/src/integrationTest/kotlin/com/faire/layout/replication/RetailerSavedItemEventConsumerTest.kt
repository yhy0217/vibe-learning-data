package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SAVED
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerSavedProduct
import com.faire.layout.persistence.DbRetailerSavedProductTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.boards.RetailerSavedItemEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BOARDS)
internal class RetailerSavedItemEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var savedToken: Token<SAVED>
    private lateinit var originalEvent: RetailerSavedItemEvent

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        productToken = Token.generate()
        savedToken = Token.generate()

        originalEvent = RetailerSavedItemEvent(
            version = 0L,
            token = savedToken,
            retailerToken = retailerToken,
            productToken = productToken,
            deleted = false,
        )

        eventBus.simulatePublish(originalEvent)
    }

    @Test
    fun `retailer saved item event creates a retailer_saved_products row`() {
        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, productToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow?.deleted).isFalse()
            assertThat(dbRow?.sourceVersion).isEqualTo(0L)
        }
    }

    @Test
    fun `retailer saved item event with deleted true marks the row deleted`() {
        eventBus.simulatePublish(originalEvent.copy(version = 1L, deleted = true))

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, productToken)
            assertThat(dbRow?.deleted).isTrue()
            assertThat(dbRow?.sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `retailer saved item event with deleted true and no existing row records it so a later stale create is rejected`() {
        val otherProductToken = Token.generate<PRODUCT>()

        eventBus.simulatePublish(
            originalEvent.copy(version = 1L, productToken = otherProductToken, deleted = true),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, otherProductToken)
            assertThat(dbRow?.deleted).isTrue()
            assertThat(dbRow?.sourceVersion).isEqualTo(1L)
        }

        // Out-of-order redelivery of the earlier (lower-version) create must not resurrect the product.
        eventBus.simulatePublish(
            originalEvent.copy(version = 0L, productToken = otherProductToken, deleted = false),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, otherProductToken)
            assertThat(dbRow?.deleted).isTrue()
            assertThat(dbRow?.sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `retailer saved item event with lower version ignored`() {
        eventBus.simulatePublish(originalEvent.copy(version = 3L, deleted = true))
        eventBus.simulatePublish(originalEvent.copy(version = 2L, deleted = false))

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, productToken)
            assertThat(dbRow?.deleted).isTrue()
            assertThat(dbRow?.sourceVersion).isEqualTo(3L)
        }
    }

    @Test
    fun `unsaving and resaving the same product works`() {
        eventBus.simulatePublish(originalEvent.copy(version = 1L, deleted = true))

        transactor.callReplicaReadOnly { session ->
            assertThat(getRetailerSavedProduct(session, retailerToken, productToken)?.deleted).isTrue()
        }

        eventBus.simulatePublish(originalEvent.copy(version = 2L, deleted = false))

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerSavedProduct(session, retailerToken, productToken)
            assertThat(dbRow?.deleted).isFalse()
            assertThat(dbRow?.sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `retailer saved item event syncing is isolated across retailers and products`() {
        val retailerToken2 = Token.generate<RETAILER>()
        val productToken2 = Token.generate<PRODUCT>()

        eventBus.simulatePublish(
            originalEvent.copy(
                token = Token.generate(),
                version = 0L,
                retailerToken = retailerToken2,
                productToken = productToken2,
            ),
        )
        eventBus.simulatePublish(originalEvent.copy(version = 4L, deleted = true))

        transactor.callReplicaReadOnly { session ->
            assertThat(getRetailerSavedProduct(session, retailerToken, productToken)?.deleted).isTrue()
            assertThat(getRetailerSavedProduct(session, retailerToken2, productToken2)?.deleted).isFalse()
        }
    }

    private fun getRetailerSavedProduct(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
    ): DbRetailerSavedProduct? {
        return session.createYawnCriteria(DbRetailerSavedProductTable) { retailerSavedProducts ->
            addEq(retailerSavedProducts.cid.retailerToken, retailerToken)
            addEq(retailerSavedProducts.cid.productToken, productToken)
        }.uniqueResult()
    }
}
