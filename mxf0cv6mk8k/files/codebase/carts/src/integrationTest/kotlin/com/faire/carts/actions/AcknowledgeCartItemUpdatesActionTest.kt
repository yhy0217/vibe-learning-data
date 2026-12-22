package com.faire.carts.actions

import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue.Reason.INVALID_MOQ
import com.faire.proto.data.CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AcknowledgeCartItemUpdatesActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var cartItemToken: Token<CART_ITEM>

    @BeforeEach
    fun setup() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()

        val product = productBuilderProvider.get().build(brand)
        productToken = product.token

        cartItemToken = retailer.addToCart(product).getSingleCartItem().token!!.toToken()
    }

    @Test
    fun `throws not found for non existent cart item token`() {
        assertThatThrownBy {
            retailer.acknowledgeCartItemUpdates(Token.generate())
        }.isNotFound()
    }

    @Test
    fun `throws unauthorized when a retailer tries to access another retailer's cart item token`() {
        val otherRetailer = retailerUserTesterFactory.create()
        assertThatThrownBy {
            otherRetailer.acknowledgeCartItemUpdates(cartItemToken)
        }.isUnauthorized()
    }

    @Test
    @RunJobs
    fun `can dismiss an issue resolution on a cart item to stop seeing the item in the removed section`() {
        unpublishProductAndAutoResolve()

        val otherProduct = productBuilderProvider.get().build(brand)
        retailer.addToCart(otherProduct)

        with(retailer.getCart().brandCarts.single().removedCartItems.values.single()) {
            assertThat(this.token!!.toToken<CART_ITEM>()).isEqualTo(cartItemToken)
            assertThat(this.itemUpdates.single().message).isEqualTo("No longer available")
        }

        retailer.acknowledgeCartItemUpdates(cartItemToken)

        assertThat(retailer.getCart().brandCarts.single().removedCartItems).isEmpty()
    }

    @Test
    @RunJobs
    fun `can mark multiple resolutions as ready for deletion`() {
        testSetupHelper.updateProduct(productToken) { event ->
            event.copy(unitMultiplier = 20L, minOrderQuantity = 40L)
        }
        taskRunner.runTask<AutoResolutionTask>()

        with(retailer.getCart().getSingleCartItem()) {
            assertThat(token!!.toToken<CART_ITEM>()).isEqualTo(cartItemToken)
            assertThat(unitMultiplier).isEqualTo(20L)
            assertThat(minOrderQuantity).isEqualTo(40L)
            assertThat(quantity).isEqualTo(40L)
            assertThat(itemUpdates.map { it.reason }).containsExactlyInAnyOrder(INVALID_MOQ, INVALID_UNIT_MULTIPLIER)
        }

        retailer.acknowledgeCartItemUpdates(cartItemToken)

        assertThat(retailer.getCart().getSingleCartItem().itemUpdates).isEmpty()
    }

    @Test
    @RunJobs
    fun `acknowledging a live OOS cart item removes it from removed_cart_items on subsequent GET`() {
        val oosProduct = productBuilderProvider.get().build(brand)
        retailer.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = oosProduct.options.single().token.id,
                    quantity = 5L,
                ),
            ),
        )
        testSetupHelper.setProductOptionAvailableQuantity(
            oosProduct.options.single(),
            InventoryQuantity.Quantity(0),
        )

        val removedCartItemToken = retailer.getCart(brandTokens = listOf(brand.token))
            .brandCarts
            .single()
            .removedCartItems
            .values
            .single { it.productToken == oosProduct.token.id }
            .token!!
            .toToken<CART_ITEM>()

        retailer.acknowledgeCartItemUpdates(removedCartItemToken)

        val cartAfterAcknowledge = retailer.getCart(brandTokens = listOf(brand.token))
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.removedCartItems.keys }).doesNotContain(removedCartItemToken.id)
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.cartItems.keys }).doesNotContain(removedCartItemToken.id)
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.savedCartItems.keys }).doesNotContain(removedCartItemToken.id)
    }

    @Test
    @RunJobs
    fun `acknowledging a fully OOS open-sizing group removes all sibling options`() {
        val openSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "S")
            .addProductOptionVariant(variationName = "size", variationValue = "M")
            .addProductOptionVariant(variationName = "size", variationValue = "L")
            .build(brand)

        retailer.updateCart(
            openSizingProduct.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = option.token.id,
                    quantity = 5L,
                )
            },
        )

        for (option in openSizingProduct.options) {
            testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(0))
        }

        val removedGroup = retailer.getCart(brandTokens = listOf(brand.token))
            .brandCarts
            .single()
            .removedCartItems
            .values
            .single { it.productToken == openSizingProduct.token.id }
        assertThat(removedGroup.productToken).isEqualTo(openSizingProduct.token.id)

        val removedGroupToken = removedGroup.token!!.toToken<CART_ITEM>()
        retailer.acknowledgeCartItemUpdates(removedGroupToken)

        val cartAfterAcknowledge = retailer.getCart(brandTokens = listOf(brand.token))
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.removedCartItems.keys }).isEmpty()
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.cartItems.keys }).doesNotContain(removedGroupToken.id)
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.cartItems.values.map { item -> item.productToken } })
            .doesNotContain(openSizingProduct.token.id)
    }

    @Test
    @RunJobs
    fun `acknowledging one OOS open-sizing style group does not dismiss another style on the same product`() {
        val openSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "color", variationValue = "Red")
            .addProductOptionVariant(variationName = "color", variationValue = "Blue")
            .addProductOptionVariant(variationName = "size", variationValue = "S")
            .addProductOptionVariant(variationName = "size", variationValue = "M")
            .build(brand)

        retailer.updateCart(
            openSizingProduct.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = option.token.id,
                    quantity = 5L,
                )
            },
        )

        for (option in openSizingProduct.options) {
            testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(0))
        }

        val removedGroups = retailer.getCart(brandTokens = listOf(brand.token))
            .brandCarts
            .single()
            .removedCartItems
            .values
            .filter { it.productToken == openSizingProduct.token.id }
        assertThat(removedGroups).hasSize(2)

        val redGroup = removedGroups.single { it.styleName == "Red" }
        val blueGroup = removedGroups.single { it.styleName == "Blue" }

        retailer.acknowledgeCartItemUpdates(redGroup.token!!.toToken())

        val cartAfterAcknowledge = retailer.getCart(brandTokens = listOf(brand.token))
        val remainingRemoved = cartAfterAcknowledge.brandCarts
            .flatMap { it.removedCartItems.values }
            .filter { it.productToken == openSizingProduct.token.id }
        assertThat(remainingRemoved.map { it.styleName }).containsExactly("Blue")
        assertThat(remainingRemoved.single().token).isEqualTo(blueGroup.token)
        assertThat(cartAfterAcknowledge.brandCarts.flatMap { it.removedCartItems.keys })
            .doesNotContain(redGroup.token)
    }

    private fun unpublishProductAndAutoResolve() {
        testSetupHelper.updateProduct(productToken) { event -> event.copy(lifecycleState = UNPUBLISHED) }
        taskRunner.runTask<AutoResolutionTask>()
    }
}
