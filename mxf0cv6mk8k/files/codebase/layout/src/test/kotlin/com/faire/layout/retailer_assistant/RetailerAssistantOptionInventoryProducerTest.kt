package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_1"
private const val OTHER_PRODUCT_TOKEN = "p_2"
private const val OPTION_TOKEN = "po_1"
private const val OTHER_OPTION_TOKEN = "po_2"

private val OPTION_KEY = OptionInventoryKey(PRODUCT_TOKEN.toToken(), OPTION_TOKEN.toToken())
private val OTHER_OPTION_KEY = OptionInventoryKey(OTHER_PRODUCT_TOKEN.toToken(), OTHER_OPTION_TOKEN.toToken())

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantOptionInventoryProducerTest {
    private val inventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher> {
        every { getAvailableUnits(any()) } answers {
            mapOf(
                OPTION_KEY to InventoryQuantity.Quantity(7L),
                OTHER_OPTION_KEY to InventoryQuantity.Quantity(2L),
            ).filterKeys { it in firstArg<Set<OptionInventoryKey>>() }
        }
    }
    private val producer = RetailerAssistantOptionInventoryProducer(inventoryFetcher)

    @Test
    fun `reads every candidate's inventory at once and groups quantities by product`() {
        val availableUnits = producer.produces(
            candidates(
                LayoutProduct(token = PRODUCT_TOKEN, options = listOf(LayoutProductOption(token = OPTION_TOKEN))),
                LayoutProduct(
                    token = OTHER_PRODUCT_TOKEN,
                    options = listOf(LayoutProductOption(token = OTHER_OPTION_TOKEN), LayoutProductOption()),
                ),
            ),
        )

        verify(exactly = 1) { inventoryFetcher.getAvailableUnits(setOf(OPTION_KEY, OTHER_OPTION_KEY)) }
        assertThat(availableUnits.forProduct(PRODUCT_TOKEN.toToken()))
            .isEqualTo(mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to InventoryQuantity.Quantity(7L)))
        assertThat(availableUnits.forProduct(OTHER_PRODUCT_TOKEN.toToken()))
            .isEqualTo(mapOf(OTHER_OPTION_TOKEN.toToken<PRODUCT_OPTION>() to InventoryQuantity.Quantity(2L)))
    }

    @Test
    fun `skips the inventory read when no option can be keyed`() {
        val availableUnits = producer.produces(
            candidates(LayoutProduct(token = PRODUCT_TOKEN, options = listOf(LayoutProductOption()))),
        )

        verify(exactly = 0) { inventoryFetcher.getAvailableUnits(any()) }
        assertThat(availableUnits.forProduct(PRODUCT_TOKEN.toToken())).isEmpty()
    }

    @Test
    fun `fills missing available units and keeps the ones an option already has`() {
        val availableUnits = producer.produces(
            candidates(
                LayoutProduct(token = PRODUCT_TOKEN, options = listOf(LayoutProductOption(token = OPTION_TOKEN))),
            ),
        )

        val filled = availableUnits.fill(listOf(option(availableUnits = null), option(availableUnits = 3L)))

        assertThat(filled.map { it.availableUnits }).containsExactly(7L, 3L)
    }

    private fun candidates(vararg products: LayoutProduct): Map<Token<PRODUCT>, LayoutProduct> {
        return products.associateBy { it.token!!.toToken() }
    }

    private fun option(availableUnits: Long?): ProductOption {
        return ProductOption(token = OPTION_TOKEN, productToken = PRODUCT_TOKEN, availableUnits = availableUnits)
    }
}
