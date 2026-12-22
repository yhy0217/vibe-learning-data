package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.persistence.RetailerBoardQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.retailers.boards.SavedProductsSettings.SAVED_PRODUCTS_XP2_260923
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class ProductBoardTokensProducerTest {

    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val settings = mockk<Settings>()
    private val producer = ProductBoardTokensProducer(transactor = transactor, settings = settings)

    private val productToken = "p_product".toToken<PRODUCT>()
    private val retailerToken = "r_retailer".toToken<RETAILER>()
    private val boardToken = "rb_board".toToken<RETAILER_BOARD>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductsQueries, RetailerQueries, RetailerBoardQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductsQueries, RetailerQueries, RetailerBoardQueries)
    }

    private fun stubTransactor() {
        every {
            transactor.callReplicaReadOnly<ProductBoardMembership>(any())
        } answers {
            val block = firstArg<(ReadSession) -> ProductBoardMembership>()
            block(session)
        }
    }

    private fun stubExistingProductAndRetailer() {
        every { ProductsQueries.existsWithToken(session, productToken) } returns true
        every { RetailerQueries.existsWithToken(session, retailerToken) } returns true
    }

    private fun stubSettings(xp2Enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), SAVED_PRODUCTS_XP2_260923) } returns xp2Enabled
    }

    private fun retailerSessionData(): RetailerSessionData {
        val retailerSessionData = mockk<RetailerSessionData>()
        every { retailerSessionData.retailerToken } returns retailerToken
        return retailerSessionData
    }

    @Test
    fun `returns empty and performs no reads when session data has no retailer token`() {
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns null

        val result = producer.produces(productToken = productToken, sessionData = sessionData)

        with(result) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    @Test
    fun `returns empty and does not consult the board query when the product does not exist in the replica`() {
        stubSettings(xp2Enabled = true)
        stubTransactor()
        every { ProductsQueries.existsWithToken(session, productToken) } returns false

        val result = producer.produces(productToken = productToken, sessionData = retailerSessionData())

        with(result) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    @Test
    fun `returns empty and does not consult the board query when the retailer does not exist in the replica`() {
        stubSettings(xp2Enabled = true)
        stubTransactor()
        every { ProductsQueries.existsWithToken(session, productToken) } returns true
        every { RetailerQueries.existsWithToken(session, retailerToken) } returns false

        val result = producer.produces(productToken = productToken, sessionData = retailerSessionData())

        with(result) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    @Test
    fun `returns board tokens from saved products`() {
        stubSettings(xp2Enabled = false)
        stubTransactor()
        stubExistingProductAndRetailer()
        every {
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                listOf(productToken),
                retailerToken,
            )
        } returns mapOf(productToken to listOf(boardToken))

        val result = producer.produces(productToken = productToken, sessionData = retailerSessionData())

        with(result) {
            assertThat(boardTokens).containsExactly(boardToken)
            assertThat(isSaved).isTrue()
        }
    }

    @Test
    fun `returns empty when the product exists but has no board rows and XP2 is off`() {
        stubSettings(xp2Enabled = false)
        stubTransactor()
        stubExistingProductAndRetailer()
        every {
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                listOf(productToken),
                retailerToken,
            )
        } returns mapOf()

        val result = producer.produces(productToken = productToken, sessionData = retailerSessionData())

        with(result) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    @Test
    fun `returns isSaved when XP2 is on and the product has a live saved row with no boards`() {
        stubSettings(xp2Enabled = true)
        stubTransactor()
        stubExistingProductAndRetailer()
        every {
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                listOf(productToken),
                retailerToken,
            )
        } returns mapOf()
        every {
            RetailerBoardQueries.findSavedProductTokens(session, listOf(productToken), retailerToken)
        } returns setOf(productToken)

        val result = producer.produces(productToken = productToken, sessionData = retailerSessionData())

        with(result) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isTrue()
        }
    }
}
