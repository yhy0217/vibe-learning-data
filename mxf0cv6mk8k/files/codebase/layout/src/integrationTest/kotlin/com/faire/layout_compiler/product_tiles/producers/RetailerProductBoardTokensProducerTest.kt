package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.TokenType.SAVED
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.retailers.boards.RetailerSavedItemEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RetailerProductBoardTokensProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var retailerProductBoardTokensProducer: RetailerProductBoardTokensProducer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `retailerProductBoardTokensProducer works correctly`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val boardProduct1 = testSetupHelper.createProductForBrand(brand.token)
        val boardProduct2 = testSetupHelper.createProductForBrand(brand.token)
        val product = testSetupHelper.createProductForBrand(brand.token)

        val boardToken = Token.generate<RETAILER_BOARD>()

        retailerUser.addProductsToBoard(setOf(boardProduct1.token, boardProduct2.token), boardToken)
        for (productToken in listOf(boardProduct1.token, boardProduct2.token, product.token)) {
            eventBus.simulatePublish(
                RetailerSavedItemEvent(
                    version = 0L,
                    token = Token.generate<SAVED>(),
                    retailerToken = retailerUser.token,
                    productToken = productToken,
                    deleted = false,
                ),
            )
        }

        val productTokens = listOf(boardProduct1, boardProduct2, product).mapToSet { it.token }
        val retailerProductBoardTokens = retailerUser.inSession {
            retailerProductBoardTokensProducer.produces(
                productTokens = productTokens,
                layoutRetailer = retailerUser.getRetailer(),
            )
        }
        with(retailerProductBoardTokens.getValue(boardProduct1.token)) {
            assertThat(boardTokens).containsExactly(boardToken)
            assertThat(isSaved).isTrue()
        }
        with(retailerProductBoardTokens.getValue(boardProduct2.token)) {
            assertThat(boardTokens).containsExactly(boardToken)
            assertThat(isSaved).isTrue()
        }
        with(retailerProductBoardTokens.getValue(product.token)) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isTrue()
        }
    }
}
