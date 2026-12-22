package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerBoardProduct
import com.faire.layout.persistence.DbRetailerBoardProductTable
import com.faire.layout.persistence.DbRetailerSavedProduct
import com.faire.layout.persistence.RetailerBoardQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.boards.RetailerBoardEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BOARDS)
internal class RetailerBoardEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var boardToken: Token<RETAILER_BOARD>
    private lateinit var productTokens: List<Token<PRODUCT>>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var originalEvent: RetailerBoardEvent

    @BeforeEach
    fun setUp() {
        boardToken = Token.generate()
        retailerToken = Token.generate()
        productTokens = (0..5).map { Token.generate() }

        originalEvent = RetailerBoardEvent(
            version = 0L,
            retailerToken = retailerToken,
            token = boardToken,
            deleted = false,
            productTokens = productTokens.toSet(),
        )

        eventBus.simulatePublish(originalEvent)
    }

    @Test
    fun `retailer board event creates retailer_board_products rows`() {
        transactor.callReplicaReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(dbRows.map { it.cid.productToken }).containsExactlyInAnyOrderElementsOf(productTokens)
            assertThat(dbRows).allMatch { !it.deleted }
            assertThat(dbRows).allMatch { it.sourceVersion == 0L }
        }
    }

    @Test
    fun `retailer board event with deleted board deletes retailer_board_products rows`() {
        eventBus.simulatePublish(originalEvent.copy(version = 1L, deleted = true))

        transactor.callReplicaReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(dbRows.map { it.cid.productToken }).containsExactlyInAnyOrderElementsOf(productTokens)
            assertThat(dbRows).allMatch { it.deleted }
        }
    }

    @Test
    fun `repeated deletion before replication prevents stale live event from restoring membership`() {
        val unseenBoardToken = Token.generate<RETAILER_BOARD>()
        val productToken = productTokens.first()
        val deletion = originalEvent.copy(
            token = unseenBoardToken,
            version = 3L,
            deleted = true,
            productTokens = setOf(productToken),
        )
        transactor.callPrimary { session ->
            DbRetailerSavedProduct.Factory.create(session, retailerToken, productToken, deleted = false, sourceVersion = 0L)
        }

        eventBus.simulatePublish(deletion)
        eventBus.simulatePublish(deletion)
        eventBus.simulatePublish(deletion.copy(version = 1L, deleted = false))

        transactor.callPrimaryReadOnly { session ->
            val boards = RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                deletion.productTokens,
                retailerToken,
            )
            assertThat(boards.getValue(productToken)).containsExactly(boardToken)
            assertThat(RetailerBoardQueries.findSavedProductTokens(session, deletion.productTokens, retailerToken))
                .containsExactly(productToken)
            val dbRows = getRetailerBoardProducts(session, unseenBoardToken, retailerToken)
            assertThat(dbRows).hasSize(1).allSatisfy { dbRow ->
                with(dbRow) {
                    assertThat(deleted).isTrue()
                    assertThat(sourceVersion).isEqualTo(deletion.version)
                }
            }
        }
    }

    @Test
    fun `deleting a partially replicated board records all memberships as deleted`() {
        val missingProductToken = Token.generate<PRODUCT>()
        val deletion = originalEvent.copy(
            version = 1L,
            deleted = true,
            productTokens = setOf(productTokens.first(), missingProductToken),
        )
        eventBus.simulatePublish(deletion)

        transactor.callPrimaryReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(dbRows.map { it.cid.productToken })
                .containsExactlyInAnyOrderElementsOf(productTokens + missingProductToken)
            assertThat(dbRows).allSatisfy { row ->
                with(row) {
                    assertThat(deleted).isTrue()
                    assertThat(sourceVersion).isEqualTo(deletion.version)
                }
            }
        }
    }

    @Test
    fun `retailer board event with updated products syncs retailer_board_products rows`() {
        val productTokensToRemove = setOf(productTokens[1], productTokens[4])
        val newProductTokens = (0..2).mapToSet { Token.generate<PRODUCT>() }
        eventBus.simulatePublish(
            originalEvent.copy(
                version = 1L,
                productTokens = productTokens.toSet().minus(productTokensToRemove).plus(newProductTokens),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(
                dbRows.map {
                    it.cid.productToken
                },
            ).containsExactlyInAnyOrderElementsOf(productTokens + newProductTokens)

            for (productToken in productTokensToRemove) {
                assertThat(dbRows.single { it.cid.productToken == productToken }.deleted).isTrue()
            }

            for (productToken in newProductTokens) {
                assertThat(dbRows.single { it.cid.productToken == productToken }.deleted).isFalse()
            }

            for (productToken in productTokens.minus(productTokensToRemove)) {
                assertThat(dbRows.single { it.cid.productToken == productToken }.deleted).isFalse()
            }

            assertThat(dbRows).allMatch { it.sourceVersion == 1L }
        }
    }

    @Test
    fun `retailer board event syncing works with multiple retailers and boards`() {
        val retailerToken2 = Token.generate<RETAILER>()
        val boardToken2 = Token.generate<RETAILER_BOARD>()
        val productTokens2 = (0..5).map { Token.generate<PRODUCT>() }

        val event2 = RetailerBoardEvent(
            version = 0L,
            retailerToken = retailerToken2,
            token = boardToken2,
            deleted = false,
            productTokens = productTokens2.toSet(),
        )
        eventBus.simulatePublish(event2)

        val updatedProductToken1 = productTokens[3]
        val updatedProductToken2 = productTokens2[1]
        eventBus.simulatePublish(
            originalEvent.copy(
                version = 5L,
                productTokens = productTokens.toSet().minus(updatedProductToken1).plus(updatedProductToken2),
            ),
        )

        eventBus.simulatePublish(
            event2.copy(
                version = 7L,
                productTokens = productTokens2.toSet().plus(updatedProductToken1).minus(updatedProductToken2),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(dbRows).allMatch { it.sourceVersion == 5L }
            assertThat(dbRows.single { it.cid.productToken == updatedProductToken1 }.deleted).isTrue()
            assertThat(dbRows.single { it.cid.productToken == updatedProductToken2 }.deleted).isFalse()
            for (productToken in productTokens.minus(updatedProductToken1)) {
                assertThat(dbRows.single { it.cid.productToken == productToken }.deleted).isFalse()
            }

            val dbRows2 = getRetailerBoardProducts(session, boardToken2, retailerToken2)
            assertThat(dbRows2).allMatch { it.sourceVersion == 7L }
            assertThat(dbRows2.single { it.cid.productToken == updatedProductToken1 }.deleted).isFalse()
            assertThat(dbRows2.single { it.cid.productToken == updatedProductToken2 }.deleted).isTrue()
            for (productToken in productTokens2.minus(updatedProductToken2)) {
                assertThat(dbRows2.single { it.cid.productToken == productToken }.deleted).isFalse()
            }
        }
    }

    @Test
    fun `retailer board event with lower version ignored`() {
        val newProductToken = Token.generate<PRODUCT>()

        eventBus.simulatePublish(
            originalEvent.copy(
                version = 3L,
                productTokens = productTokens.toSet().plus(newProductToken),
            ),
        )

        eventBus.simulatePublish(
            originalEvent.copy(
                version = 2L,
                productTokens = productTokens.toSet(),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRows = getRetailerBoardProducts(session, boardToken, retailerToken)
            assertThat(dbRows.map { it.cid.productToken })
                .containsExactlyInAnyOrderElementsOf(productTokens + setOf(newProductToken))
            assertThat(dbRows).allMatch { !it.deleted }
            assertThat(dbRows).allMatch { it.sourceVersion == 3L }
        }
    }

    @Test
    fun `deleting and adding the same product to board will work`() {
        val newProductToken = Token.generate<PRODUCT>()

        eventBus.simulatePublish(
            originalEvent.copy(
                version = 1L,
                productTokens = productTokens.toSet().plus(newProductToken),
            ),
        )

        eventBus.simulatePublish(
            originalEvent.copy(
                version = 2L,
                productTokens = productTokens.dropLast(1).toSet(), // delete the last product from board
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRow = session.createYawnCriteria(DbRetailerBoardProductTable) { retailerBoardProducts ->
                addEq(retailerBoardProducts.cid.retailerBoardToken, boardToken)
                addEq(retailerBoardProducts.cid.retailerToken, retailerToken)
                addEq(retailerBoardProducts.cid.productToken, productTokens.last())
            }.uniqueResult()
            assertThat(dbRow?.deleted).isTrue()
        }

        eventBus.simulatePublish(
            originalEvent.copy(
                version = 3L,
                productTokens = productTokens.toSet(), // adding back the product
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRow = session.createYawnCriteria(DbRetailerBoardProductTable) { retailerBoardProducts ->
                addEq(retailerBoardProducts.cid.retailerBoardToken, boardToken)
                addEq(retailerBoardProducts.cid.retailerToken, retailerToken)
                addEq(retailerBoardProducts.cid.productToken, productTokens.last())
            }.uniqueResult()
            assertThat(dbRow?.deleted).isFalse()
        }
    }

    private fun getRetailerBoardProducts(
        session: ReadSession,
        boardToken: Token<RETAILER_BOARD>,
        retailerToken: Token<RETAILER>,
    ): List<DbRetailerBoardProduct> {
        return session.createYawnCriteria(DbRetailerBoardProductTable) { retailerBoardProducts ->
            addEq(retailerBoardProducts.cid.retailerBoardToken, boardToken)
            addEq(retailerBoardProducts.cid.retailerToken, retailerToken)
        }.list()
    }
}
