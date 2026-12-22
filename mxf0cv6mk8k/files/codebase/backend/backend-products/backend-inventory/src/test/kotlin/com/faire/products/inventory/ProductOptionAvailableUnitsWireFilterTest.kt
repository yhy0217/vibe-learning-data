package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.ProductOptionAvailableUnitsWireFilter.WarmupResults
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionAvailableUnitsWireFilterTest {
    private val productOptionAvailableInventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher>()
    private val wireFilter = ProductOptionAvailableUnitsWireFilter(productOptionAvailableInventoryFetcher)

    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val inventoryKey = OptionInventoryKey(productToken = productToken, optionToken = optionToken)

    private fun productOption(
        token: Token<PRODUCT_OPTION>? = this.optionToken,
        productToken: Token<PRODUCT>? = this.productToken,
        availableUnits: Long? = null,
    ): ProductOption = ProductOption(token = token?.id, productToken = productToken?.id, availableUnits = availableUnits)

    @Test
    fun `batchWarmup returns empty results without fetching when every option already has availableUnits`() {
        val warmupResults = wireFilter.batchWarmup(listOf(productOption(availableUnits = 5L)))

        assertThat(warmupResults.inventoryQuantityMap).isEmpty()
    }

    @Test
    fun `batchWarmup returns empty results without fetching when options missing availableUnits have no inventory key`() {
        val draftOption = productOption(token = null, productToken = null)

        val warmupResults = wireFilter.batchWarmup(listOf(draftOption))

        assertThat(warmupResults.inventoryQuantityMap).isEmpty()
    }

    @Test
    fun `batchWarmup fetches quantities only for options missing availableUnits with a valid inventory key`() {
        val optionWithUnits = productOption(token = Token.generate(), availableUnits = 5L)
        val draftOptionMissingUnits = productOption(token = null, productToken = null)
        val optionMissingUnits = productOption()
        every { productOptionAvailableInventoryFetcher.getAvailableUnits(setOf(inventoryKey)) } returns
            mapOf(inventoryKey to InventoryQuantity.Quantity(7))

        val warmupResults = wireFilter.batchWarmup(listOf(optionWithUnits, draftOptionMissingUnits, optionMissingUnits))

        assertThat(warmupResults.inventoryQuantityMap).isEqualTo(mapOf(inventoryKey to InventoryQuantity.Quantity(7)))
    }

    @Test
    fun `filter returns the option unchanged when the warmup results are empty`() {
        val option = productOption()

        assertThat(wireFilter.filter(option, WarmupResults.EMPTY)).isEqualTo(option)
    }

    @Test
    fun `filter returns the option unchanged when it has no inventory key`() {
        val draftOption = productOption(token = null, productToken = null)
        val warmupResults = WarmupResults(mapOf(inventoryKey to InventoryQuantity.Quantity(7)))

        assertThat(wireFilter.filter(draftOption, warmupResults)).isEqualTo(draftOption)
    }

    @Test
    fun `filter returns the option unchanged when its inventory key is missing from the warmup results`() {
        val option = productOption()
        val otherKey = OptionInventoryKey(productToken = productToken, optionToken = Token.generate())
        val warmupResults = WarmupResults(mapOf(otherKey to InventoryQuantity.Quantity(7)))

        assertThat(wireFilter.filter(option, warmupResults)).isEqualTo(option)
    }

    @Test
    fun `filter populates availableUnits from a tracked quantity in the warmup results`() {
        val option = productOption()
        val warmupResults = WarmupResults(mapOf(inventoryKey to InventoryQuantity.Quantity(7)))

        assertThat(wireFilter.filter(option, warmupResults)).isEqualTo(option.copy(availableUnits = 7L))
    }

    @Test
    fun `filter clears availableUnits when the warmup results report untracked inventory`() {
        val option = productOption()
        val warmupResults = WarmupResults(mapOf(inventoryKey to InventoryQuantity.Untracked))

        assertThat(wireFilter.filter(option, warmupResults)).isEqualTo(option.copy(availableUnits = null))
    }
}
