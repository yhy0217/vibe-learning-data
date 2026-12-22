package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.inventory.LayoutProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutQuickAddOptionAvailableInventoryProducerTest {
    private val productOptionAvailableInventoryFetcher = mockk<LayoutProductOptionAvailableInventoryFetcher>()
    private val producer = LayoutQuickAddOptionAvailableInventoryProducer(
        productOptionAvailableInventoryFetcher = productOptionAvailableInventoryFetcher,
    )

    @Test
    fun `produces inventory only for products with one purchasable option`() {
        val singlePurchasableProductToken = Token.generate<PRODUCT>()
        val singlePurchasableOptionToken = Token.generate<PRODUCT_OPTION>()
        val multiPurchasableProductToken = Token.generate<PRODUCT>()
        val outOfStockProductToken = Token.generate<PRODUCT>()
        val inventoryInformation = InventoryInformation(
            availableQuantity = InventoryQuantity.Quantity(10),
            updatedAt = DateTime(0),
        )

        every {
            productOptionAvailableInventoryFetcher.getProductOptionInventoryInfo(any())
        } returns mapOf()
        every {
            productOptionAvailableInventoryFetcher.getProductOptionInventoryInfo(setOf(singlePurchasableProductToken))
        } returns mapOf(singlePurchasableOptionToken to inventoryInformation)

        val result = producer.produces(
            products = listOf(
                layoutProduct(
                    token = singlePurchasableProductToken,
                    allowSalesWhenOutOfStock = false,
                    options = listOf(
                        layoutProductOption(token = singlePurchasableOptionToken, state = Product.State.FOR_SALE),
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                    ),
                ),
                layoutProduct(
                    token = multiPurchasableProductToken,
                    allowSalesWhenOutOfStock = true,
                    options = listOf(
                        layoutProductOption(state = Product.State.FOR_SALE),
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                    ),
                ),
                layoutProduct(
                    token = outOfStockProductToken,
                    allowSalesWhenOutOfStock = false,
                    options = listOf(
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                        layoutProductOption(state = Product.State.SALES_PAUSED),
                    ),
                ),
            ),
        )

        assertThat(result).containsExactly(entry(singlePurchasableOptionToken, inventoryInformation))
    }

    private fun layoutProduct(
        token: Token<PRODUCT>,
        allowSalesWhenOutOfStock: Boolean,
        options: List<LayoutProductOption>,
    ): LayoutProduct {
        return LayoutProduct(
            token = token.id,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            options = options,
        )
    }

    private fun layoutProductOption(
        token: Token<PRODUCT_OPTION> = Token.generate(),
        state: Product.State,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token.id,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = state,
        )
    }
}
