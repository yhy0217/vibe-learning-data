package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.TokenType.SAVED
import com.faire.core.event.TestEventBus
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.retailers.boards.RetailerBoardEvent
import com.faire.retailers.boards.RetailerSavedItemEvent
import com.faire.retailers.boards.SavedProductsSettings.SAVED_PRODUCTS_XP2_260923
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

@MiskTest(startService = true)
@TagProductArea(ProductArea.BOARDS)
internal class LayoutRetailerBoardDataLoaderTest {
    @MiskTestModule val module = TestLayoutAppModule()
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var retailerBoardDataLoader: RetailerBoardDataLoader
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var boardToken: Token<RETAILER_BOARD>
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        boardToken = Token.generate()
        productTokens = (0..4).map { Token.generate() }

        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 0L,
                retailerToken = retailerToken,
                token = boardToken,
                deleted = false,
                productTokens = setOf(productTokens[0]),
            ),
        )
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = productTokens[0],
                deleted = false,
            ),
        )
    }

    @Test
    fun `generateBoardsPerProducts returns an entry for every requested product`() {
        val result = retailerBoardDataLoader.generateBoardsPerProducts(productTokens, retailerToken)

        assertThat(result).hasSize(productTokens.size)
        assertThat(result[productTokens[0]]).containsExactly(boardToken)
        for (productToken in productTokens.drop(1)) {
            assertThat(result[productToken]).isEmpty()
        }
    }

    @Test
    fun `generateBoardsPerProducts omits a board replica row whose saved product is not live`() {
        val unsavedProductToken = productTokens[2]
        eventBus.simulatePublish(
            RetailerBoardEvent(
                version = 0L,
                retailerToken = retailerToken,
                token = Token.generate<RETAILER_BOARD>(),
                deleted = false,
                productTokens = setOf(unsavedProductToken),
            ),
        )

        val result = retailerBoardDataLoader.generateBoardsPerProducts(productTokens, retailerToken)

        assertThat(result[unsavedProductToken]).isEmpty()
        assertThat(result[productTokens[0]]).containsExactly(boardToken)
    }

    @Test
    fun `generateBoardsPerProducts pads products with no boards for the given retailer`() {
        val otherRetailerToken = Token.generate<RETAILER>()

        val result = retailerBoardDataLoader.generateBoardsPerProducts(productTokens, otherRetailerToken)

        assertThat(result).hasSize(productTokens.size)
        for (productToken in productTokens) {
            assertThat(result[productToken]).isEmpty()
        }
    }

    @Test
    fun `generateProductBoardTokens includes live saved products when XP2 is on`() {
        settingsMutator.writeSingleValue(SAVED_PRODUCTS_XP2_260923, true)
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = productTokens[1],
                deleted = false,
            ),
        )

        val result = withRetailerSession {
            retailerBoardDataLoader.generateProductBoardTokens(productTokens, retailerToken)
        }

        with(result.getValue(productTokens[0])) {
            assertThat(boardTokens).containsExactly(boardToken)
            assertThat(isSaved).isTrue()
        }
        with(result.getValue(productTokens[1])) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isTrue()
        }
        with(result.getValue(productTokens[2])) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    @Test
    fun `generateProductBoardTokens skips saved product reads when XP2 is off`() {
        settingsMutator.writeSingleValue(SAVED_PRODUCTS_XP2_260923, false)
        eventBus.simulatePublish(
            RetailerSavedItemEvent(
                version = 0L,
                token = Token.generate<SAVED>(),
                retailerToken = retailerToken,
                productToken = productTokens[1],
                deleted = false,
            ),
        )

        val result = withRetailerSession {
            retailerBoardDataLoader.generateProductBoardTokens(productTokens, retailerToken)
        }

        with(result.getValue(productTokens[0])) {
            assertThat(boardTokens).containsExactly(boardToken)
            assertThat(isSaved).isTrue()
        }
        with(result.getValue(productTokens[1])) {
            assertThat(boardTokens).isEmpty()
            assertThat(isSaved).isFalse()
        }
    }

    private fun <T> withRetailerSession(block: () -> T): T {
        val sessionData = sessionDataProvider.setRetailerUser(retailerToken = retailerToken)
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.of(sessionData))),
        ) {
            block()
        }
    }
}
