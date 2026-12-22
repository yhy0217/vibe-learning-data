package com.faire.carts.actions

import com.faire.api.isNotFound
import com.faire.carts.TestCartsAppModule
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.isSelected
import com.faire.carts.persistence.CartQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.PrePackProductBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.UpdateCartRequestV2
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BatchUpdateCartItemSelectedActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var productOptionToken: String

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        productOptionToken = product.options.first().token.id
    }

    @Test
    fun `new cart items start selected`() {
        val cartItemToken = addToCart()

        assertThat(isSelected(cartItemToken)).isTrue()
    }

    @Test
    fun `unselects and re-selects an item`() {
        val cartItemToken = addToCart()

        batchUpdate(cartItemToken to false)
        assertThat(isSelected(cartItemToken)).isFalse()

        batchUpdate(cartItemToken to true)
        assertThat(isSelected(cartItemToken)).isTrue()
    }

    @Test
    fun `updates every item named in one request`() {
        val firstCartItemToken = addToCart()
        val secondProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brandBuilderProvider.get().build())
        val secondCartItemToken = addToCart(secondProduct.options.first().token.id)

        batchUpdate(firstCartItemToken to false, secondCartItemToken to true)

        assertThat(isSelected(firstCartItemToken)).isFalse()
        assertThat(isSelected(secondCartItemToken)).isTrue()
    }

    @Test
    fun `does not update a cart item belonging to another retailer`() {
        val otherRetailerUser = retailerUserTesterFactory.create()
        val otherCartItemToken = otherRetailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOptionToken,
                        quantity = 1L,
                    ),
                ),
            ),
        ).singleAddedItemToken()

        assertThatThrownBy { batchUpdate(otherCartItemToken to false) }
            .isNotFound("Missing cart items with tokens [${otherCartItemToken.id}]")
        assertThat(isSelected(otherCartItemToken, otherRetailerUser)).isTrue()
    }

    @Test
    fun `rejects an unknown cart item token`() {
        val unknownCartItemToken = Token.generate<CART_ITEM>()

        assertThatThrownBy { batchUpdate(unknownCartItemToken to false) }
            .isNotFound("Missing cart items with tokens [${unknownCartItemToken.id}]")
    }

    @Test
    fun `unselecting an item that is saved for later succeeds`() {
        // Editing `selected` on non-active items is not exposed through the UI right now,
        // but `selected` and `savedForLater` are decoupled
        val cartItemToken = addToCart()
        saveForLater(cartItemToken)

        batchUpdate(cartItemToken to false)

        assertThat(isSelected(cartItemToken)).isFalse()
    }

    @Test
    fun `saving an unselected item for later then un-saving it for later does not re-select it`() {
        val cartItemToken = addToCart()
        batchUpdate(cartItemToken to false)

        saveForLater(cartItemToken)
        assertThat(isSelected(cartItemToken)).isFalse()

        saveForLater(cartItemToken, savedForLater = false)
        assertThat(isSelected(cartItemToken)).isFalse()
    }

    @Test
    fun `removing an unselected item re-selects it`() {
        val cartItemToken = addToCart()
        batchUpdate(cartItemToken to false)

        updateQuantity(cartItemToken, quantity = 0L)
        val reAddedCartItemToken = addToCart()

        assertThat(reAddedCartItemToken).isEqualTo(cartItemToken)
        assertThat(isSelected(cartItemToken)).isTrue()
    }

    @Test
    fun `changing the quantity of an unselected item leaves it unselected`() {
        val cartItemToken = addToCart()
        batchUpdate(cartItemToken to false)

        updateQuantity(cartItemToken, quantity = 2L)

        assertThat(isSelected(cartItemToken)).isFalse()
    }

    @Test
    fun `unselecting one option of a prepack unselects every option in the prepack`() {
        val prepackItemTokens = addPrepackToCart()

        batchUpdate(prepackItemTokens.last() to false)

        assertThat(retailerUser.getCart().getSingleCartItem().selected).isFalse()
        assertThat(selectedFlagsFor(prepackItemTokens)).containsOnly(false)
    }

    @Test
    fun `re-selecting one option of a prepack re-selects every option in the prepack`() {
        val prepackItemTokens = addPrepackToCart()
        batchUpdate(prepackItemTokens.last() to false)
        assertThat(retailerUser.getCart().getSingleCartItem().selected).isFalse()
        assertThat(selectedFlagsFor(prepackItemTokens)).containsOnly(false)

        batchUpdate(prepackItemTokens.first() to true)

        assertThat(retailerUser.getCart().getSingleCartItem().selected).isTrue()
        assertThat(selectedFlagsFor(prepackItemTokens)).containsOnly(true)
    }

    @Test
    fun `unselecting one option of an open-sizing style unselects every option in that style`() {
        val optionTokens = addOpenSizingProductToCart(shipDatesBySize = mapOf("S" to null, "M" to null))

        batchUpdate(optionTokens.getValue("S") to false)

        assertThat(retailerUser.getCart().getSingleCartItem().selected).isFalse()
        assertThat(selectedFlagsFor(optionTokens.values.toList())).containsOnly(false)
    }

    @Test
    fun `fans out selection across two different shipping windows of the same open-sizing style`() {
        val optionTokens = addOpenSizingProductToCart(
            shipDatesBySize = mapOf(
                "S" to clock.currentDateTime().plusDays(10),
                "M" to clock.currentDateTime().plusDays(60),
            ),
        )

        batchUpdate(optionTokens.getValue("S") to false)

        // `selected` state is kept consistent across the whole style regardless of shipping window
        // since users meet the MOQ across all cart items. This ensures consistency with MOQ validation in checkout
        // and is consistent with how `savedForLater` is updated.
        val cartItems = retailerUser.getCart().getAllCartItems()
        with(cartItems) {
            assertThat(single { it.token == optionTokens.getValue("S").id }.selected).isFalse()
            assertThat(single { it.token == optionTokens.getValue("M").id }.selected).isFalse()
        }
    }

    @Test
    fun `adding a new size to an already-unselected open-sizing style inherits its unselected state`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "S")
            .addProductOptionVariant(variationName = "size", variationValue = "M")
            .build(brand)
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        val sCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()
        batchUpdate(sCartItemToken to false)

        val mCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()

        assertThat(retailerUser.getCart().getSingleCartItem().selected).isFalse()
        assertThat(selectedFlagsFor(listOf(sCartItemToken, mCartItemToken))).containsOnly(false)
    }

    @Test
    fun `adding a new size to an already-unselected open-sizing style inherits its unselected state even if it is saved for later`() {
        // S and M ship in different windows, so the cross-sibling savedForLater consistency validator (which
        // tracks savedForLater per displayed tile, i.e. per shipping window) does not consider saving S for
        // later here a mixed group with M.
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                expectedShipDate = clock.currentDateTime().plusDays(10),
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "M",
                expectedShipDate = clock.currentDateTime().plusDays(60),
            )
            .build(brand)
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        val sCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()
        batchUpdate(sCartItemToken to false)
        saveForLater(sCartItemToken)

        val mCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()

        // It might be better to default `mCartItemToken` to `selected` (which means also updating `sCartItemToken`),
        // but this is so rare right now it's not worth the added complexity.
        // The actual fix might be to not allow mixed-SFL state within the same open sizing group.
        assertThat(selectedFlagsFor(listOf(sCartItemToken, mCartItemToken))).containsOnly(false)
    }

    @Test
    fun `adding a new size with a different shipping window to an already-unselected open-sizing style inherits its unselected state`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "S",
                expectedShipDate = clock.currentDateTime().plusDays(10),
            )
            .addProductOptionVariant(
                variationName = "size",
                variationValue = "M",
                expectedShipDate = clock.currentDateTime().plusDays(60),
            )
            .build(brand)
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        val sCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()
        batchUpdate(sCartItemToken to false)

        val mCartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(UpdateCartRequestV2.CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
            ),
        ).singleAddedItemToken()

        // S and M ship in different windows and render as two tiles, but selection is still kept consistent
        // across the whole style, the same as when they share a shipping window.
        assertThat(selectedFlagsFor(listOf(sCartItemToken, mCartItemToken))).containsOnly(false)
    }

    @Test
    fun `re-adding a previously removed size of an unselected open-sizing style keeps it unselected`() {
        val optionTokens = addOpenSizingProductToCart(shipDatesBySize = mapOf("S" to null, "M" to null))
        val sToken = optionTokens.getValue("S")
        val mToken = optionTokens.getValue("M")
        batchUpdate(sToken to false)
        assertThat(selectedFlagsFor(listOf(sToken, mToken))).containsOnly(false)

        updateQuantity(mToken, quantity = 0L)
        assertThat(selectedFlagsFor(listOf(sToken))).containsOnly(false)
        assertThat(selectedFlagsFor(listOf(mToken))).containsOnly(true)

        updateQuantity(mToken, quantity = 1L)

        assertThat(selectedFlagsFor(listOf(sToken, mToken))).containsOnly(false)
    }

    @Test
    fun `adding a new size does not inherit selection from a removed sibling`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "A", expectedShipDate = null)
            .addProductOptionVariant(variationName = "size", variationValue = "B", expectedShipDate = null)
            .addProductOptionVariant(variationName = "size", variationValue = "New", expectedShipDate = null)
            .build(brand)

        val optionTokens = listOf("A", "B").associateWith { size ->
            addToCart(productOptionToken = product.options.single { it.name == size }.token.id)
        }
        // Cart items with quantity set to 0 have their `selected` state reset.
        // Since cart items are sorted by token, remove the first one to make sure we aren't naively copying over its
        // `selected` state.
        val (removedToken, activeToken) = optionTokens.values.sortedBy { it.id }.let { it[0] to it[1] }

        updateQuantity(removedToken, quantity = 0L)
        batchUpdate(activeToken to false)
        assertThat(selectedFlagsFor(listOf(activeToken))).containsOnly(false)
        assertThat(selectedFlagsFor(listOf(removedToken))).containsOnly(true)

        val newToken = addToCart(productOptionToken = product.options.single { it.name == "New" }.token.id)

        assertThat(selectedFlagsFor(listOf(activeToken, newToken))).containsOnly(false)
        assertThat(selectedFlagsFor(listOf(removedToken))).containsOnly(true)
    }

    @Test
    fun `re-adding a size does not inherit selection from another removed sibling`() {
        val optionTokens = addOpenSizingProductToCart(shipDatesBySize = mapOf("A" to null, "B" to null, "C" to null))
        val reAddToken = optionTokens.getValue("C")
        // Cart items with quantity set to 0 have their `selected` state reset.
        // Since cart items are sorted by token, remove the first one to make sure we aren't naively copying over its
        // `selected` state.
        val (removedToken, activeToken) = listOf(optionTokens.getValue("A"), optionTokens.getValue("B"))
            .sortedBy { it.id }
            .let { it[0] to it[1] }

        updateQuantity(removedToken, quantity = 0L)
        batchUpdate(activeToken to false)
        assertThat(selectedFlagsFor(listOf(activeToken, reAddToken))).containsOnly(false)
        assertThat(selectedFlagsFor(listOf(removedToken))).containsOnly(true)

        updateQuantity(reAddToken, quantity = 0L)
        updateQuantity(reAddToken, quantity = 1L)

        assertThat(selectedFlagsFor(listOf(activeToken, reAddToken))).containsOnly(false)
        assertThat(selectedFlagsFor(listOf(removedToken))).containsOnly(true)
    }

    private fun addPrepackToCart(): List<Token<CART_ITEM>> {
        val brand = brandBuilderProvider.get().build()
        val prePack = prePackProductBuilderProvider.get().build(brand)

        val response = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(productOptionToken = prePack.token.id, quantity = 1L),
                ),
            ),
        )
        val prepackItemTokens = response.updatedBrandData.single().updatedCartItemTokens.map { it.toToken<CART_ITEM>() }
        assertThat(prepackItemTokens).hasSizeGreaterThan(1)
        return prepackItemTokens
    }

    private fun addOpenSizingProductToCart(shipDatesBySize: Map<String, DateTime?>): Map<String, Token<CART_ITEM>> {
        val brand = brandBuilderProvider.get().build()
        var builder = productBuilderProvider.get().setUnitMultiplier(1L).setPerStyleMinOrderQuantity(1L)
        for ((size, shipDate) in shipDatesBySize) {
            builder = builder.addProductOptionVariant(variationName = "size", variationValue = size, expectedShipDate = shipDate)
        }
        val product = builder.build(brand)

        return shipDatesBySize.keys.associateWith { size ->
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        UpdateCartRequestV2.CartItemForUpdate(
                            productOptionToken = product.options.single { it.name == size }.token.id,
                            quantity = 1L,
                        ),
                    ),
                ),
            ).singleAddedItemToken()
        }
    }

    // Check underlying DB state to ensure all cart items grouped into one item in the API response are updated
    private fun selectedFlagsFor(cartItemTokens: List<Token<CART_ITEM>>): List<Boolean> {
        return transactor.callReplicaReadOnly { session ->
            val dbCartItemsByToken = CartQueries.findByToken(session, retailerUser.cartToken)
                .getItems(includeDeleted = true)
                .associateBy { it.token }
            cartItemTokens.map { dbCartItemsByToken.getValue(it).selected }
        }
    }

    private fun addToCart(productOptionToken: String = this.productOptionToken): Token<CART_ITEM> {
        return retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = productOptionToken,
                        quantity = 1L,
                    ),
                ),
            ),
        ).singleAddedItemToken()
    }

    private fun saveForLater(cartItemToken: Token<CART_ITEM>, savedForLater: Boolean = true) {
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = cartItemToken.id,
                        quantity = 1L,
                        savedForLater = savedForLater,
                    ),
                ),
            ),
        )
    }

    private fun updateQuantity(cartItemToken: Token<CART_ITEM>, quantity: Long) {
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(token = cartItemToken.id, quantity = quantity),
                ),
            ),
        )
    }

    private fun batchUpdate(vararg selectedByCartItemToken: Pair<Token<CART_ITEM>, Boolean>) {
        retailerUser.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(
                selectedByCartItemToken = selectedByCartItemToken.associate { (cartItemToken, selected) ->
                    cartItemToken.id to selected
                },
            ),
        )
    }

    private fun isSelected(cartItemToken: Token<CART_ITEM>, user: RetailerUserTester = retailerUser): Boolean {
        return user.getCart().brandCarts
            .mapNotNull { it.cartItems[cartItemToken.id] ?: it.savedCartItems[cartItemToken.id] }
            .single()
            .isSelected()
    }
}
