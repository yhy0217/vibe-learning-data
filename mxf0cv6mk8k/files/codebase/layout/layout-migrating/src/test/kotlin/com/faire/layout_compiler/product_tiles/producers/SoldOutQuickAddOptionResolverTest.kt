package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.QuickAddProduct
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class SoldOutQuickAddOptionResolverTest {
    @Test
    fun `products with a purchasable option are left unchanged`() {
        val quickAddProduct = quickAddProduct(optionCount = 1, onlyProductOptionToken = Token.generate<PRODUCT_OPTION>().id)

        val result = SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(
            quickAddProduct = quickAddProduct,
            product = layoutProduct(listOf(option(state = FOR_SALE), option(state = SALES_PAUSED))),
        )

        assertThat(result).isEqualTo(quickAddProduct)
    }

    @Test
    fun `the only published sold out option becomes the quick add option`() {
        val soldOutOptionToken = Token.generate<PRODUCT_OPTION>()
        val product = layoutProduct(
            listOf(
                option(token = soldOutOptionToken, state = SALES_PAUSED, availableUnits = 0L),
                option(state = SALES_PAUSED, lifecycleState = UNPUBLISHED),
            ),
        )

        with(SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(quickAddProduct(), product)) {
            assertThat(optionCount).isEqualTo(1)
            assertThat(onlyProductOptionToken).isEqualTo(soldOutOptionToken.id)
            assertThat(onlyProductOptionAvailableUnits).isEqualTo(0L)
            assertThat(onlyProductOptionUnitMultiplier).isEqualTo(UNIT_MULTIPLIER)
            assertThat(allowSalesWhenOutOfStock).isFalse()
        }
    }

    @Test
    fun `the only published sold out prepack option sets items per prepack`() {
        val soldOutOptionToken = Token.generate<PREPACK>()
        val product = layoutProduct(
            listOf(
                option(
                    token = soldOutOptionToken,
                    state = SALES_PAUSED,
                    availableUnits = 0L,
                    unitCountPerCartItem = 6L,
                ),
            ),
        )

        with(SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(quickAddProduct(), product)) {
            assertThat(optionCount).isEqualTo(1)
            assertThat(onlyProductOptionToken).isEqualTo(soldOutOptionToken.id)
            assertThat(onlyProductOptionUnitMultiplier).isEqualTo(1)
            assertThat(onlyProductOptionItemsPerPrepack).isEqualTo(6L)
        }
    }

    @Test
    fun `several sold out options leave no quick add option`() {
        val product = layoutProduct(listOf(option(state = SALES_PAUSED), option(state = SALES_PAUSED)))

        with(SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(quickAddProduct(), product)) {
            assertThat(optionCount).isEqualTo(2)
            assertThat(onlyProductOptionToken).isNull()
        }
    }

    private fun layoutProduct(options: List<LayoutProductOption>): LayoutProduct {
        return LayoutProduct(
            token = PRODUCT_TOKEN.id,
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            unitMultiplier = UNIT_MULTIPLIER,
            options = options,
        )
    }

    private fun option(
        token: Token<*> = Token.generate<PRODUCT_OPTION>(),
        state: Product.State,
        lifecycleState: Product.LifecycleState = PUBLISHED,
        availableUnits: Long? = null,
        unitCountPerCartItem: Long? = null,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token.id,
            state = state,
            lifecycleState = lifecycleState,
            availableUnits = availableUnits,
            unitCountPerCartItem = unitCountPerCartItem,
        )
    }

    private fun quickAddProduct(optionCount: Int = 0, onlyProductOptionToken: String? = null): QuickAddProduct {
        return QuickAddProduct(
            productToken = PRODUCT_TOKEN,
            state = SALES_PAUSED,
            lifecycleState = PUBLISHED,
            unitMultiplier = UNIT_MULTIPLIER,
            minOrderQuantity = 1L,
            perStyleMinOrderQuantity = 0L,
            allowSalesWhenOutOfStock = false,
            hasActiveCustomizations = false,
            hasPrepacksAvailable = false,
            optionCount = optionCount,
            onlyProductOptionToken = onlyProductOptionToken,
            onlyProductOptionAvailableUnits = null,
            onlyProductOptionUnitMultiplier = null,
        )
    }
}

private const val UNIT_MULTIPLIER = 6L
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
