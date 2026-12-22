package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.TokenType.SAVED
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.Transactor
import com.faire.retailers.boards.RetailerBoardEvent
import com.faire.retailers.boards.RetailerSavedItemEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BOARDS)
internal class RetailerBoardQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var transactor: Transactor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var boardToken: Token<RETAILER_BOARD>
    private lateinit var board2Token: Token<RETAILER_BOARD>
    private lateinit var deletedBoardToken: Token<RETAILER_BOARD>
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        boardToken = Token.generate()
        board2Token = Token.generate()
        deletedBoardToken = Token.generate()
        productTokens = (0..4).map { Token.generate() }

        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 0L,
                retailerToken = retailerToken,
                token = boardToken,
                deleted = false,
                productTokens = productTokens.toSet(),
            ),
        )
        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 0L,
                retailerToken = retailerToken,
                token = board2Token,
                deleted = false,
                productTokens = setOf(productTokens[0]),
            ),
        )
        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 0L,
                retailerToken = retailerToken,
                token = deletedBoardToken,
                deleted = false,
                productTokens = setOf(productTokens[0]),
            ),
        )
        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 1L,
                retailerToken = retailerToken,
                token = deletedBoardToken,
                deleted = true,
                productTokens = setOf(productTokens[0]),
            ),
        )
    }

    @Test
    fun `generateBoardsPerProductsFromSavedProducts returns boards only for products that are saved`() {
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = productTokens[0],
                deleted = false,
            ),
        )

        val result = transactor.callReplicaReadOnly { session ->
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(session, productTokens, retailerToken)
        }

        assertThat(result.keys).containsOnly(productTokens[0])
        assertThat(result[productTokens[0]]).containsExactlyInAnyOrder(boardToken, board2Token)
    }

    @Test
    fun `generateBoardsPerProductsFromSavedProducts excludes deleted saved products`() {
        val savedToken = Token.generate<SAVED>()
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = savedToken,
                retailerToken = retailerToken,
                productToken = productTokens[0],
                deleted = false,
            ),
        )
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 1L,
                token = savedToken,
                retailerToken = retailerToken,
                productToken = productTokens[0],
                deleted = true,
            ),
        )

        val result = transactor.callReplicaReadOnly { session ->
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(session, productTokens, retailerToken)
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `generateBoardsPerProductsFromSavedProducts returns empty map for empty input`() {
        val result = transactor.callReplicaReadOnly { session ->
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(session, listOf(), retailerToken)
        }
        assertThat(result).isEmpty()
    }

    @Test
    fun `findSavedProductTokens returns live saved products including those with no board membership`() {
        val orphanProductToken = Token.generate<PRODUCT>()
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = productTokens[0],
                deleted = false,
            ),
        )
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = orphanProductToken,
                deleted = false,
            ),
        )
        val deletedSavedToken = Token.generate<SAVED>()
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = deletedSavedToken,
                retailerToken = retailerToken,
                productToken = productTokens[1],
                deleted = false,
            ),
        )
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 1L,
                token = deletedSavedToken,
                retailerToken = retailerToken,
                productToken = productTokens[1],
                deleted = true,
            ),
        )

        val result = transactor.callReplicaReadOnly { session ->
            RetailerBoardQueries.findSavedProductTokens(
                session = session,
                productTokens = productTokens + orphanProductToken,
                retailerToken = retailerToken,
            )
        }

        assertThat(result).containsExactlyInAnyOrder(productTokens[0], orphanProductToken)
    }
}
