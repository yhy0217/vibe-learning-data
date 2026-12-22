package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isPurchasable
import com.faire.layout.retailer_assistant.RetailerAssistantOptionStockCalculator.OptionCounts
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantOptionStockCalculatorTest {
    private val inStock = option(availableUnits = 3)
    private val untracked = option(availableUnits = null)
    private val soldOut = option(availableUnits = 0)
    private val preorder = option(availableUnits = 0).copy(orderabilityType = ProductOption.OrderabilityType.PREORDER)
    private val paused = option(state = Product.State.SALES_PAUSED, availableUnits = 5)

    @Test
    fun `counts in-stock and preorderable options`() {
        val counts = RetailerAssistantOptionStockCalculator.count(
            options = listOf(inStock, untracked, soldOut, preorder, paused),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(counts).isEqualTo(
            OptionCounts(optionCount = 5, inStockOptionCount = 3, preorderableOptionCount = 1),
        )
    }

    @Test
    fun `treats every option as in stock when the product allows sales when out of stock`() {
        val counts = RetailerAssistantOptionStockCalculator.count(
            options = listOf(soldOut, paused),
            allowSalesWhenOutOfStock = true,
        )

        assertThat(counts).isEqualTo(
            OptionCounts(optionCount = 2, inStockOptionCount = 2, preorderableOptionCount = 0),
        )
    }

    @Test
    fun `counts no options for an empty list`() {
        val counts = RetailerAssistantOptionStockCalculator.count(options = listOf(), allowSalesWhenOutOfStock = false)

        assertThat(counts).isEqualTo(
            OptionCounts(optionCount = 0, inStockOptionCount = 0, preorderableOptionCount = 0),
        )
    }

    @ParameterizedTest(name = "{0} {1} option with allowSalesWhenOutOfStock={2} is in stock: {3}")
    @CsvSource(
        "PUBLISHED, FOR_SALE, false, true",
        "PUBLISHED, SALES_PAUSED, false, false",
        "PUBLISHED, SALES_PAUSED, true, true",
        "PUBLISHED, NOT_FOR_SALE, true, false",
        "DRAFT, FOR_SALE, false, false",
        "UNPUBLISHED, FOR_SALE, true, false",
    )
    fun `is in stock only when the core purchasability rule allows the option`(
        lifecycleState: Product.LifecycleState,
        state: Product.State,
        allowSalesWhenOutOfStock: Boolean,
        expectedInStock: Boolean,
    ) {
        val option = option(availableUnits = 5).copy(lifecycleState = lifecycleState, state = state)

        assertThat(RetailerAssistantOptionStockCalculator.isInStock(option, allowSalesWhenOutOfStock))
            .isEqualTo(expectedInStock)
        assertThat(RetailerAssistantOptionStockCalculator.isInStock(option, allowSalesWhenOutOfStock))
            .isEqualTo(option.isPurchasable(allowSalesWhenOutOfStock))
    }

    private fun option(state: Product.State = Product.State.FOR_SALE, availableUnits: Long?): ProductOption {
        return ProductOption(
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = state,
            availableUnits = availableUnits,
        )
    }
}
