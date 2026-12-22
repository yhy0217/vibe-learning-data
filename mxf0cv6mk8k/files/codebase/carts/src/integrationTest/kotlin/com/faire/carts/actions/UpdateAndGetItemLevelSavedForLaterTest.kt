package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.PrePackProductBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateAndGetItemLevelSavedForLaterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Test
    fun `save item for later and getCart returns it in savedCartItems`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product1.options.first().token.id,
                        quantity = 1L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = product2.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val cart = retailerUser.getCart()
        val brandCart = cart.brandCarts.single()

        assertThat(brandCart.cartItems).hasSize(1)
        with(brandCart.cartItems.values.single()) {
            assertThat(productToken).isEqualTo(product1.token.id)
            assertThat(savedForLater).isFalse()
        }

        assertThat(brandCart.savedCartItems).hasSize(1)
        with(brandCart.savedCartItems.values.single()) {
            assertThat(productToken).isEqualTo(product2.token.id)
            assertThat(savedForLater).isTrue()
        }
    }

    @Test
    fun `unsave item moves it back to cartItems`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val createResponse = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val cartItemToken = createResponse.singleAddedItemToken()

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            assertThat(savedCartItems).hasSize(1)
        }

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        token = cartItemToken.id,
                        quantity = 1L,
                        savedForLater = false,
                    ),
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(cartItems.values.single().savedForLater).isFalse()
            assertThat(savedCartItems).isEmpty()
        }
    }

    @Test
    fun `unsave item bumps addedToCartAt so it appears at the top of cartItems`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val savedProduct = productBuilderProvider.get().build(brand)
        val activeProduct = productBuilderProvider.get().build(brand)

        val savedItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = savedProduct.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        ).singleAddedItemToken()
        clock.advance(1, TimeUnit.MINUTES)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(productOptionToken = activeProduct.options.first().token.id, quantity = 1L),
                ),
            ),
        )
        clock.advance(1, TimeUnit.MINUTES)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(token = savedItemToken.id, quantity = 1L, savedForLater = false),
                ),
            ),
        )

        val cartItems = retailerUser.getCart().getAllCartItems()
        assertThat(cartItems).extracting<String> { it.productToken!! }
            .containsExactly(savedProduct.token.id, activeProduct.token.id)
        assertThat(cartItems.first().addedToCartAt).isEqualTo(clock.currentTimeMillis())
    }

    @Test
    fun `unsave item bumps its brand cart lastItemAddedAt so the brand appears first`() {
        val retailerUser = retailerUserTesterFactory.create()
        val savedBrand = brandBuilderProvider.get().build()
        val activeBrand = brandBuilderProvider.get().build()
        val savedProduct = productBuilderProvider.get().build(savedBrand)
        val activeProduct = productBuilderProvider.get().build(activeBrand)

        val savedItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = savedProduct.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        ).singleAddedItemToken()
        clock.advance(1, TimeUnit.MINUTES)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(productOptionToken = activeProduct.options.first().token.id, quantity = 1L),
                ),
            ),
        )
        clock.advance(1, TimeUnit.MINUTES)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(token = savedItemToken.id, quantity = 1L, savedForLater = false),
                ),
            ),
        )

        val brandCarts = retailerUser.getCart().brandCarts
        assertThat(brandCarts).extracting<String> { it.brandToken!! }
            .containsExactly(savedBrand.token.id, activeBrand.token.id)
        assertThat(brandCarts.first().lastItemAddedAt).isEqualTo(clock.currentTimeMillis())
    }

    @Test
    fun `setting savedForLater false on an active item does not bump addedToCartAt`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val addedAt = clock.currentTimeMillis()

        val cartItemToken = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(productOptionToken = product.options.first().token.id, quantity = 1L),
                ),
            ),
        ).singleAddedItemToken()
        clock.advance(1, TimeUnit.MINUTES)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(token = cartItemToken.id, quantity = 2L, savedForLater = false),
                ),
            ),
        )

        assertThat(retailerUser.getCart().getAllCartItems().single().addedToCartAt).isEqualTo(addedAt)
    }

    @Test
    fun `update without savedForLater does not change existing saved state`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)

        val createResponse = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val cartItemToken = createResponse.singleAddedItemToken()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        token = cartItemToken.id,
                        quantity = 2L,
                    ),
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(savedCartItems).hasSize(1)
            assertThat(cartItems).isEmpty()
        }
    }

    @Test
    fun `save prepack for later and getCart returns it in savedCartItems`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val prePack = prePackProductBuilderProvider.get().build(brand)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = prePack.token.id,
                        quantity = 1L,
                    ),
                ),
            ),
        )

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = prePack.token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            assertThat(savedCartItems).hasSize(1)
            assertThat(savedCartItems.values.single().savedForLater).isTrue()
        }
    }

    @Test
    fun `saved items are excluded from brand cart total and amountAdded`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val activeProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val savedProduct = productBuilderProvider.get()
            .setPricesByWholesale(20_00L)
            .setUnitMultiplier(1L)
            .build(brand)

        val updateResponse = retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = activeProduct.options.first().token.id,
                        quantity = 1L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = savedProduct.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val brandData = updateResponse.updatedBrandData.single()
        assertThat(brandData.amountAdded).isEqualToUSD(10_00)
    }

    @Test
    fun `no-minimum brand cart with every item saved for later is below minimum`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(0L)
            .setReorderMinimumAmountCents(0L)
            .build()
        val product = productBuilderProvider.get().build(brand)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = product.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            assertThat(savedCartItems).hasSize(1)
            assertThat(state).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        }
    }

    @Test
    fun `no-minimum brand cart with an active item alongside saved items is ready for checkout`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(0L)
            .setReorderMinimumAmountCents(0L)
            .build()
        val activeProduct = productBuilderProvider.get().build(brand)
        val savedProduct = productBuilderProvider.get().build(brand)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = activeProduct.options.first().token.id,
                        quantity = 1L,
                    ),
                    CartItemForUpdate(
                        productOptionToken = savedProduct.options.first().token.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(savedCartItems).hasSize(1)
            assertThat(state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        }
    }

    @Test
    fun `removing an SFL item then re-adding it returns it to active cart, not SFL`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productOptionToken = product.options.first().token.id

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOptionToken,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOptionToken,
                        quantity = 0L,
                    ),
                ),
            ),
        )

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(
                        productOptionToken = productOptionToken,
                        quantity = 1L,
                    ),
                ),
            ),
        )

        val brandCart = retailerUser.getCart().brandCarts.single()
        assertThat(brandCart.cartItems).hasSize(1)
        assertThat(brandCart.savedCartItems).isEmpty()
        assertThat(brandCart.cartItems.values.single().savedForLater).isFalse()
    }

    @Test
    fun `rejects update that sets savedForLater inconsistently across open-sizing options`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = createOpenSizingProduct(listOf("S", "M", "L"))
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L, savedForLater = true),
                        CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L, savedForLater = false),
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `does not reject saving all options of one shipping-window tile while another tile of the same style stays active`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val builder = productBuilderProvider.get()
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
        val product = builder.build(brand)
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        // S and M are on different shipping windows, so they render as two separate tiles. Saving the entire
        // S tile while M stays active is consistent per-tile and must not be rejected as a mixed group, even
        // though it would look mixed if shipping window were ignored by the grouping key.
        assertThatCode {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L, savedForLater = true),
                        CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L),
                    ),
                ),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects saving one option of a shipping-window tile when its sibling row is not in the request`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()
        val shipDate = clock.currentDateTime().plusDays(30)
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "S", expectedShipDate = shipDate)
            .addProductOptionVariant(variationName = "size", variationValue = "M", expectedShipDate = shipDate)
            .build(brand)
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L),
                    CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L),
                ),
            ),
        )

        // Save only S. M is an existing row on the same shipping-window tile that is absent from this request;
        // its window must still be resolved from its own option (this previously threw NoSuchElementException)
        // so the resulting mixed state is detected.
        assertThatThrownBy {
            retailerUser.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        CartItemForUpdate(productOptionToken = optionS.token.id, quantity = 1L, savedForLater = true),
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `adding a size to a saved-for-later open-sizing tile saves the new size for later too`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = createOpenSizingProduct(listOf("S", "M"))
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }
        saveSingleOptionForLater(retailerUser, optionS.token.id)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
            ),
        )

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            val savedCartItem = savedCartItems.values.single()
            assertThat(savedCartItem.savedForLater).isTrue()
            assertThat(savedCartItem.associatedCartItemTokens + savedCartItem.token).hasSize(2)
        }
    }

    @Test
    fun `re-adding a removed size to a saved-for-later open-sizing tile saves it for later again`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = createOpenSizingProduct(listOf("S", "M"))
        val optionS = product.options.single { it.name == "S" }
        val optionM = product.options.single { it.name == "M" }
        saveSingleOptionForLater(retailerUser, optionS.token.id)
        updateQuantity(retailerUser, optionM.token.id, 1L)
        updateQuantity(retailerUser, optionM.token.id, 0L)

        updateQuantity(retailerUser, optionM.token.id, 1L)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).isEmpty()
            val savedCartItem = savedCartItems.values.single()
            assertThat(savedCartItem.savedForLater).isTrue()
            assertThat(savedCartItem.associatedCartItemTokens + savedCartItem.token).hasSize(2)
        }
    }

    @Test
    fun `adding a size on another shipping window to a saved-for-later style saves it for later too`() {
        val retailerUser = retailerUserTesterFactory.create()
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
        saveSingleOptionForLater(retailerUser, optionS.token.id)

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(CartItemForUpdate(productOptionToken = optionM.token.id, quantity = 1L)),
            ),
        )

        val savedForLaterByProductOptionToken = with(retailerUser.getCart().brandCarts.single()) {
            (cartItems + savedCartItems).values.associate { it.productOptionToken to it.savedForLater }
        }
        assertThat(savedForLaterByProductOptionToken)
            .containsExactlyInAnyOrderEntriesOf(mapOf(optionS.token.id to true, optionM.token.id to true))
    }

    private fun saveSingleOptionForLater(retailerUser: RetailerUserTester, productOptionToken: String) {
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    CartItemForUpdate(productOptionToken = productOptionToken, quantity = 1L, savedForLater = true),
                ),
            ),
        )
    }

    private fun updateQuantity(retailerUser: RetailerUserTester, productOptionToken: String, quantity: Long) {
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(CartItemForUpdate(productOptionToken = productOptionToken, quantity = quantity)),
            ),
        )
    }

    // Uses variationName = "size" so all options share one styleName and group into a single open-sizing item.
    private fun createOpenSizingProduct(sizes: List<String>): TestSetupProduct {
        val brand = brandBuilderProvider.get().build()
        var builder = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
        for (size in sizes) {
            builder = builder.addProductOptionVariant(variationName = "size", variationValue = size)
        }
        return builder.build(brand)
    }
}
