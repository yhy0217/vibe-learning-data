package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutQuickAddProductAdapterTest {
    private val adapter = LayoutQuickAddProductAdapter(
        productOptionAvailableInventoryFetcher = mockk<ProductOptionAvailableInventoryFetcher>(relaxed = true),
    )

    @Test
    fun `fromProduct counts only purchasable options when allowSalesWhenOutOfStock is false`() {
        val forSaleOptionToken = Token.generate<PRODUCT_OPTION>()
        val product = layoutProduct(
            allowSalesWhenOutOfStock = false,
            options = listOf(
                layoutProductOption(token = forSaleOptionToken, state = Product.State.FOR_SALE),
                layoutProductOption(state = Product.State.SALES_PAUSED),
                layoutProductOption(state = Product.State.SALES_PAUSED),
            ),
        )

        with(adapter.fromProduct(product)) {
            assertThat(optionCount).isEqualTo(1)
            assertThat(onlyProductOptionToken).isEqualTo(forSaleOptionToken.id)
        }
    }

    @Test
    fun `fromProduct includes SALES_PAUSED options when allowSalesWhenOutOfStock is true`() {
        val product = layoutProduct(
            allowSalesWhenOutOfStock = true,
            options = listOf(
                layoutProductOption(state = Product.State.FOR_SALE),
                layoutProductOption(state = Product.State.SALES_PAUSED),
                layoutProductOption(state = Product.State.SALES_PAUSED),
                layoutProductOption(state = Product.State.NOT_FOR_SALE),
            ),
        )

        with(adapter.fromProduct(product)) {
            assertThat(optionCount).isEqualTo(3)
            assertThat(onlyProductOptionToken).isNull()
        }
    }

    @Test
    fun `fromProduct handles fully out of stock products without throwing`() {
        val product = layoutProduct(
            allowSalesWhenOutOfStock = false,
            options = listOf(
                layoutProductOption(state = Product.State.SALES_PAUSED),
                layoutProductOption(state = Product.State.SALES_PAUSED),
            ),
        )

        with(adapter.fromProduct(product)) {
            assertThat(optionCount).isEqualTo(0)
            assertThat(onlyProductOptionToken).isNull()
        }
    }

    @Test
    fun `fromProduct sets items per prepack for a single prepack option`() {
        val prepackToken = Token.generate<PREPACK>()
        val product = layoutProduct(
            allowSalesWhenOutOfStock = false,
            hasPrePacksAvailable = true,
            options = listOf(
                layoutProductOption(
                    token = prepackToken,
                    state = Product.State.FOR_SALE,
                    unitCountPerCartItem = 6L,
                ),
            ),
        )

        with(adapter.fromProduct(product)) {
            assertThat(onlyProductOptionToken).isEqualTo(prepackToken.id)
            assertThat(onlyProductOptionUnitMultiplier).isEqualTo(1)
            assertThat(onlyProductOptionItemsPerPrepack).isEqualTo(6L)
        }
    }

    @Test
    fun `fromProduct leaves items per prepack unset for a regular option`() {
        val product = layoutProduct(
            allowSalesWhenOutOfStock = false,
            options = listOf(
                layoutProductOption(
                    state = Product.State.FOR_SALE,
                    unitCountPerCartItem = 1L,
                ),
            ),
        )

        assertThat(
            adapter.fromProduct(product)
                .onlyProductOptionItemsPerPrepack,
        ).isNull()
    }

    private fun layoutProduct(
        allowSalesWhenOutOfStock: Boolean,
        hasPrePacksAvailable: Boolean = false,
        options: List<LayoutProductOption>,
    ): LayoutProduct {
        return LayoutProduct(
            token = Token.generate<PRODUCT>().id,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            unitMultiplier = 1L,
            minOrderQuantity = 1L,
            perStyleMinOrderQuantity = 1L,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            hasActiveCustomizations = false,
            hasPrePacksAvailable = hasPrePacksAvailable,
            options = options,
        )
    }

    private fun layoutProductOption(
        token: Token<*> = Token.generate<PRODUCT_OPTION>(),
        state: Product.State,
        unitCountPerCartItem: Long? = null,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token.id,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = state,
            unitCountPerCartItem = unitCountPerCartItem,
        )
    }
}
