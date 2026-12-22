package com.faire.product_promo_messages

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.layout.persistence.CartPromoPrepackItem
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN: Token<PRODUCT> = "p_promo_availability".toToken()
private val FOR_SALE_OPTION: Token<PRODUCT_OPTION> = "po_for_sale".toToken()
private val PAUSED_OPTION: Token<PRODUCT_OPTION> = "po_paused".toToken()
private val SOFT_DELETED_PAUSED_OPTION: Token<PRODUCT_OPTION> = "po_soft_deleted_paused".toToken()
private val PREPACK_TOKEN = Token.generate<PREPACK>()
private val SECOND_PACK_OPTION = Token.generate<PRODUCT_OPTION>()

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class CartItemAvailabilityFilterTest {
    @Test
    fun `keeps a for-sale item that has available units`() {
        val cartItem = cartItem("ci_for_sale", FOR_SALE_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity(3)),
        )

        assertThat(result).containsExactly(cartItem)
    }

    @Test
    fun `drops an item whose option is sales paused`() {
        val forSaleItem = cartItem("ci_for_sale", FOR_SALE_OPTION)
        val pausedItem = cartItem("ci_paused", PAUSED_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(forSaleItem, pausedItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(
                FOR_SALE_OPTION to InventoryQuantity.Quantity(3),
                PAUSED_OPTION to InventoryQuantity.Quantity(3),
            ),
        )

        assertThat(result).containsExactly(forSaleItem)
    }

    @Test
    fun `drops every item of a published product that is sales paused`() {
        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem("ci_for_sale", FOR_SALE_OPTION)),
            productsByToken = mapOf(PRODUCT_TOKEN to product(state = Product.State.SALES_PAUSED)),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity(3)),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps an item of a sales paused product that is not published`() {
        val cartItem = cartItem("ci_for_sale", FOR_SALE_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem),
            productsByToken = mapOf(
                PRODUCT_TOKEN to product(
                    state = Product.State.SALES_PAUSED,
                    lifecycleState = Product.LifecycleState.DRAFT,
                ),
            ),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity(3)),
        )

        assertThat(result).containsExactly(cartItem)
    }

    @Test
    fun `drops an item with no available units when merchandising type has not replicated`() {
        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem("ci_for_sale", FOR_SALE_OPTION)),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity.Zero),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps display items with no inventory or with paused or deleted options`() {
        val displayItems = listOf(
            cartItem("ci_for_sale", FOR_SALE_OPTION),
            cartItem("ci_paused", PAUSED_OPTION),
            cartItem("ci_soft_deleted", SOFT_DELETED_PAUSED_OPTION),
        ).map { it.copy(merchandisingType = Product.MerchandisingType.DISPLAY) }

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = displayItems,
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity.Zero),
        )

        assertThat(result).containsExactlyElementsOf(displayItems)
    }

    @Test
    fun `keeps an item with no available units when the product allows sales when out of stock`() {
        val cartItem = cartItem("ci_for_sale", FOR_SALE_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product(allowSalesWhenOutOfStock = true)),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity.Zero),
        )

        assertThat(result).containsExactly(cartItem)
    }

    @Test
    fun `drops a sales paused option even when the product allows sales when out of stock`() {
        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem("ci_paused", PAUSED_OPTION)),
            productsByToken = mapOf(PRODUCT_TOKEN to product(allowSalesWhenOutOfStock = true)),
            availableUnitsByOptionToken = mapOf(PAUSED_OPTION to InventoryQuantity.Untracked),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps a soft-deleted option even when it is sales paused and has no available units`() {
        val cartItem = cartItem("ci_soft_deleted", SOFT_DELETED_PAUSED_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(cartItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(SOFT_DELETED_PAUSED_OPTION to InventoryQuantity.Quantity.Zero),
        )

        assertThat(result).containsExactly(cartItem)
    }

    @Test
    fun `keeps items whose product or inventory is unknown`() {
        val unknownProductItem = cartItem("ci_unknown_product", FOR_SALE_OPTION)
        val unknownInventoryItem = cartItem("ci_unknown_inventory", FOR_SALE_OPTION)

        assertThat(
            CartItemAvailabilityFilter.availableItems(
                cartItems = listOf(unknownProductItem),
                productsByToken = mapOf(),
                availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity.Zero),
            ),
        ).containsExactly(unknownProductItem)
        assertThat(
            CartItemAvailabilityFilter.availableItems(
                cartItems = listOf(unknownInventoryItem),
                productsByToken = mapOf(PRODUCT_TOKEN to product()),
                availableUnitsByOptionToken = mapOf(),
            ),
        ).containsExactly(unknownInventoryItem)
    }

    @Test
    fun `drops every row of a pack that cannot be filled and keeps a loose item of the same size`() {
        val firstMember = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)
        val secondMember = cartItem("ci_pack_second", SECOND_PACK_OPTION).copy(prepackToken = PREPACK_TOKEN)
        val looseItem = cartItem("ci_loose", SECOND_PACK_OPTION)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(firstMember, secondMember, looseItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(
                FOR_SALE_OPTION to InventoryQuantity.Quantity(1),
                SECOND_PACK_OPTION to InventoryQuantity.Quantity(1),
            ),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems()),
        )

        assertThat(result).containsExactly(looseItem)
    }

    @Test
    fun `drops a pack with a missing option when overselling is not allowed`() {
        val item = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)

        val result = availableItemsWithMissingPackOption(item, allowSalesWhenOutOfStock = false)

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps a pack with a missing option when overselling is allowed`() {
        val item = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)

        val result = availableItemsWithMissingPackOption(item, allowSalesWhenOutOfStock = true)

        assertThat(result).containsExactly(item)
    }

    @Test
    fun `keeps every row of a paused display pack with no stock`() {
        val items = listOf(
            cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN),
            cartItem("ci_pack_second", SECOND_PACK_OPTION).copy(prepackToken = PREPACK_TOKEN),
        ).map { it.copy(merchandisingType = Product.MerchandisingType.DISPLAY) }

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = items,
            productsByToken = mapOf(PRODUCT_TOKEN to product(state = Product.State.SALES_PAUSED)),
            availableUnitsByOptionToken = mapOf(SECOND_PACK_OPTION to InventoryQuantity.Quantity.Zero),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems()),
        )

        assertThat(result).containsExactlyElementsOf(items)
    }

    @Test
    fun `drops a pack with a paused option even if that option's cart row is missing and overselling is allowed`() {
        val firstMember = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(firstMember),
            productsByToken = mapOf(PRODUCT_TOKEN to product(allowSalesWhenOutOfStock = true)),
            availableUnitsByOptionToken = mapOf(),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems(secondOptionState = Product.State.SALES_PAUSED)),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps a pack that can fill one pack even when the cart requests more and one option is untracked`() {
        val item = cartItem("ci_pack_second", SECOND_PACK_OPTION).copy(prepackToken = PREPACK_TOKEN, quantity = 4L)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(item),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(
                FOR_SALE_OPTION to InventoryQuantity.Untracked,
                SECOND_PACK_OPTION to InventoryQuantity.Quantity(2),
            ),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems()),
        )

        assertThat(result).containsExactly(item)
    }

    @Test
    fun `keeps a pack with a present option that has no inventory row`() {
        val item = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(item),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity(1)),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems()),
        )

        assertThat(result).containsExactly(item)
    }

    @Test
    fun `keeps a known prepack intact when its definition is missing`() {
        val item = cartItem("ci_pack_first", FOR_SALE_OPTION).copy(prepackToken = PREPACK_TOKEN)
        val pausedItem = cartItem("ci_pack_second", PAUSED_OPTION).copy(prepackToken = PREPACK_TOKEN)

        val result = CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(item, pausedItem),
            productsByToken = mapOf(PRODUCT_TOKEN to product()),
            availableUnitsByOptionToken = mapOf(),
        )

        assertThat(result).containsExactly(item, pausedItem)
    }

    private fun availableItemsWithMissingPackOption(
        item: CartItemPromoDetail,
        allowSalesWhenOutOfStock: Boolean,
    ): List<CartItemPromoDetail> {
        return CartItemAvailabilityFilter.availableItems(
            cartItems = listOf(item),
            productsByToken = mapOf(PRODUCT_TOKEN to product(allowSalesWhenOutOfStock = allowSalesWhenOutOfStock)),
            availableUnitsByOptionToken = mapOf(FOR_SALE_OPTION to InventoryQuantity.Quantity(1)),
            prepackItemsByToken = mapOf(PREPACK_TOKEN to prepackItems(secondOptionState = null)),
        )
    }
}

private fun prepackItems(
    secondOptionState: Product.State? = Product.State.FOR_SALE,
): List<CartPromoPrepackItem> {
    return listOf(
        CartPromoPrepackItem(
            prepackToken = PREPACK_TOKEN,
            productToken = PRODUCT_TOKEN,
            productOptionToken = FOR_SALE_OPTION,
            quantityPerPack = 1L,
            saleState = Product.State.FOR_SALE,
        ),
        CartPromoPrepackItem(
            prepackToken = PREPACK_TOKEN,
            productToken = PRODUCT_TOKEN,
            productOptionToken = SECOND_PACK_OPTION,
            quantityPerPack = 2L,
            saleState = secondOptionState,
        ),
    )
}

private fun cartItem(token: String, optionToken: Token<PRODUCT_OPTION>): CartItemPromoDetail {
    return CartItemPromoDetail(
        cartItemToken = token.toToken<CART_ITEM>(),
        productToken = PRODUCT_TOKEN,
        productOptionToken = optionToken,
        quantity = 1L,
        priceCents = 1_000L,
        currency = CurrencyUnit.USD,
        testerPriceCents = null,
        testerPriceCurrency = null,
        includesTester = false,
    )
}

private fun product(
    state: Product.State = Product.State.FOR_SALE,
    lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    allowSalesWhenOutOfStock: Boolean = false,
): LayoutProduct {
    return LayoutProduct(
        token = PRODUCT_TOKEN.id,
        state = state,
        lifecycleState = lifecycleState,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        options = listOf(
            LayoutProductOption(
                token = FOR_SALE_OPTION.id,
                state = Product.State.FOR_SALE,
            ),
            LayoutProductOption(
                token = PAUSED_OPTION.id,
                state = Product.State.SALES_PAUSED,
            ),
            LayoutProductOption(
                token = SOFT_DELETED_PAUSED_OPTION.id,
                state = Product.State.SALES_PAUSED,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
            ),
        ),
    )
}
