package com.faire.carts.producers

import com.faire.carts.CartItemWithoutProductFieldsFixture
import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.cartItemToken
import com.faire.proto.data.CartItemWithoutProductFields
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryAvailableCartItemsProducerTest {
    private val producer = CartSummaryAvailableCartItemsProducer()

    @Test
    fun `keeps available items`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()

        assertThat(produce(listOf(cartItem))).containsExactly(cartItem)
    }

    @Test
    fun `excludes saved-for-later items`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()
        val savedForLaterItem = CartItemWithoutProductFieldsFixture.create(savedForLater = true)

        assertThat(produce(listOf(cartItem, savedForLaterItem))).containsExactly(cartItem)
    }

    @Test
    fun `excludes zero-quantity items`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()
        val autoRemovedItem = CartItemWithoutProductFieldsFixture.create(quantity = 0L)

        assertThat(produce(listOf(cartItem, autoRemovedItem))).containsExactly(cartItem)
    }

    @Test
    fun `excludes out-of-stock items`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()
        val outOfStockItem = CartItemWithoutProductFieldsFixture.create()

        val result = produce(
            cartItems = listOf(cartItem, outOfStockItem),
            unavailableCartItemReasons = mapOf(outOfStockItem.cartItemToken to UnavailableReason.OUT_OF_STOCK),
        )

        assertThat(result).containsExactly(cartItem)
    }

    @Test
    fun `excludes every item sharing an out-of-stock product option`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val outOfStockItem = CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken)
        val sameOptionItem = CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken)

        val result = produce(
            cartItems = listOf(outOfStockItem, sameOptionItem),
            unavailableCartItemReasons = mapOf(outOfStockItem.cartItemToken to UnavailableReason.OUT_OF_STOCK),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `excludes every size of an out-of-stock prepack`() {
        val prepackToken = Token.generate<PREPACK>()
        val sizeS = CartItemWithoutProductFieldsFixture.create(productCollectionToken = prepackToken)
        val sizeM = CartItemWithoutProductFieldsFixture.create(productCollectionToken = prepackToken)

        val result = produce(
            cartItems = listOf(sizeS, sizeM),
            unavailableCartItemReasons = mapOf(
                sizeS.cartItemToken to UnavailableReason.OUT_OF_STOCK,
                sizeM.cartItemToken to UnavailableReason.OUT_OF_STOCK,
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps a single item that shares a product option with an out-of-stock prepack size`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val prepackSize = CartItemWithoutProductFieldsFixture.create(
            productOptionToken = productOptionToken,
            productCollectionToken = Token.generate<PREPACK>(),
        )
        val singleItem = CartItemWithoutProductFieldsFixture.create(productOptionToken = productOptionToken)

        val result = produce(
            cartItems = listOf(prepackSize, singleItem),
            unavailableCartItemReasons = mapOf(prepackSize.cartItemToken to UnavailableReason.OUT_OF_STOCK),
        )

        assertThat(result).containsExactly(singleItem)
    }

    @Test
    fun `excludes the same unavailable items that the cart item list auto-removes`() {
        val cartItem = CartItemWithoutProductFieldsFixture.create()
        val outOfStockItem = CartItemWithoutProductFieldsFixture.create()
        val deletedItem = CartItemWithoutProductFieldsFixture.create()
        val cartItems = listOf(cartItem, outOfStockItem, deletedItem)
        val unavailableCartItemReasons = mapOf(
            outOfStockItem.cartItemToken to UnavailableReason.OUT_OF_STOCK,
            deletedItem.cartItemToken to UnavailableReason.DELETED,
        )

        val result = produce(cartItems = cartItems, unavailableCartItemReasons = unavailableCartItemReasons)
        val autoRemovedTokens = AutoRemovedCartItemTokenProducer().produces(
            autoRemovedCartItems = listOf(),
            autoResolvedCartItemWithoutProductFields = AutoResolvedCartItemsWithoutProductFields(listOf()),
            unavailableCartItemReasons = unavailableCartItemReasons,
        )

        assertThat(autoRemovedTokens).containsExactlyInAnyOrder(outOfStockItem.cartItemToken, deletedItem.cartItemToken)
        assertThat(result).containsExactlyElementsOf(cartItems.filterNot { it.cartItemToken in autoRemovedTokens })
    }

    @Test
    fun `keeps out-of-stock and deleted items on brand invoice carts`() {
        val outOfStockItem = CartItemWithoutProductFieldsFixture.create()
        val deletedItem = CartItemWithoutProductFieldsFixture.create()

        val result = produce(
            cartItems = listOf(outOfStockItem, deletedItem),
            unavailableCartItemReasons = mapOf(
                outOfStockItem.cartItemToken to UnavailableReason.OUT_OF_STOCK,
                deletedItem.cartItemToken to UnavailableReason.DELETED,
            ),
            isCartForBrandInvoice = true,
        )

        assertThat(result).containsExactly(outOfStockItem, deletedItem)
    }

    @Test
    fun `keeps out-of-stock and deleted items on purchase order carts`() {
        val outOfStockItem = CartItemWithoutProductFieldsFixture.create()
        val deletedItem = CartItemWithoutProductFieldsFixture.create()

        val result = produce(
            cartItems = listOf(outOfStockItem, deletedItem),
            unavailableCartItemReasons = mapOf(
                outOfStockItem.cartItemToken to UnavailableReason.OUT_OF_STOCK,
                deletedItem.cartItemToken to UnavailableReason.DELETED,
            ),
            isCartForPurchaseOrder = true,
        )

        assertThat(result).containsExactly(outOfStockItem, deletedItem)
    }

    @Test
    fun `excludes unselected items when only selected items count`() {
        val selectedItem = CartItemWithoutProductFieldsFixture.create()
        val unselectedItem = unselected(CartItemWithoutProductFieldsFixture.create())

        val result = produce(cartItems = listOf(selectedItem, unselectedItem), includeOnlySelectedItems = true)

        assertThat(result).containsExactly(selectedItem)
    }

    @Test
    fun `keeps unselected items when every item counts`() {
        val selectedItem = CartItemWithoutProductFieldsFixture.create()
        val unselectedItem = unselected(CartItemWithoutProductFieldsFixture.create())

        assertThat(produce(cartItems = listOf(selectedItem, unselectedItem))).containsExactly(selectedItem, unselectedItem)
    }

    private fun unselected(cartItem: CartItemWithoutProductFields): CartItemWithoutProductFields {
        return cartItem.copy(cartItem = cartItem.cartItem!!.copy(selected = false))
    }

    private fun produce(
        cartItems: List<CartItemWithoutProductFields>,
        unavailableCartItemReasons: Map<Token<CART_ITEM>, UnavailableReason> = mapOf(),
        isCartForBrandInvoice: Boolean = false,
        isCartForPurchaseOrder: Boolean = false,
        includeOnlySelectedItems: Boolean = false,
    ): List<CartItemWithoutProductFields> = producer.produces(
        cartItemsWithoutProductFields = cartItems,
        cartItemsForAvailabilityCheck = CartSummaryCartItemsForAvailabilityCheckProducer().produces(cartItems),
        unavailableCartItemReasons = unavailableCartItemReasons,
        isCartForBrandInvoice = isCartForBrandInvoice,
        isCartForPurchaseOrder = isCartForPurchaseOrder,
        includeOnlySelectedItems = includeOnlySelectedItems,
    ).cartItemsWithoutProductFields
}
