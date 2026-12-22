package com.faire.carts.availability

import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartV2
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2OutOfStockBrandStatsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        val data = outOfStockCartItemTestSetup.create()
        retailerUser = data.retailerUser
        product = data.product
    }

    @Test
    @RunJobs
    fun `GetCart excludes OOS items from BrandCartV2 total, cart items, and minimum-progress when toggle is on`() {
        val cart = retailerUser.getCart()

        val brandCart = cart.brandCarts.single()
        assertThat(brandCart.cartItems).isEmpty()
        assertThat(brandCart.total?.amountCents).isEqualTo(0L)
        // With no checkoutable items, minimum-progress equals the full brand minimum.
        assertThat(brandCart.amountBelowMinimum?.amountCents)
            .isEqualTo(brandCart.minimumOrderAmount?.amountCents)
    }

    @Test
    @RunJobs
    fun `item returns to active cart after inventory is restored`() {
        val cartWhileOos = retailerUser.getCart()
        val brandCartWhileOos = cartWhileOos.brandCarts.single()
        assertThat(brandCartWhileOos.cartItems).isEmpty()
        assertThat(brandCartWhileOos.removedCartItems.values.single().productToken).isEqualTo(product.token.id)
        val originalQuantity = brandCartWhileOos.removedCartItems.values.single().quantity

        testSetupHelper.setProductOptionAvailableQuantity(
            product.options.single(),
            InventoryQuantity.Quantity(100L),
        )

        val cartAfterRestock = retailerUser.getCart()
        val brandCartAfterRestock = cartAfterRestock.brandCarts.single()
        assertThat(brandCartAfterRestock.removedCartItems).isEmpty()
        assertThat(brandCartAfterRestock.cartItems.values.single().productToken).isEqualTo(product.token.id)
        assertThat(brandCartAfterRestock.cartItems.values.single().quantity).isEqualTo(originalQuantity)
    }

    @Test
    @RunJobs
    fun `prepack returns to active cart after inventory is restored`() {
        val prepackCart = addSoldOutPrepackToCart()

        prepackCart.restock()

        val activeItems = prepackCart.activeItems()
        assertThat(activeItems).isNotEmpty()
        assertThat(activeItems.map { it.quantity }).containsOnly(1L)
    }

    @Test
    @RunJobs
    fun `prepack stays removed from cart after inventory is restored when the flattened prepack toggle is off`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        settingsMutator.writeSingleValue(LIVE_OOS_CART_ITEMS_PREPACK_261117, false)
        val prepackCart = addSoldOutPrepackToCart()
        taskRunner.runTask<AutoResolutionTask>()

        // The legacy prepack quantity-reduction resolver fires a "Zero quantity for cart item
        // issue resolution" ERROR when reducing the prepack to 0. Drain it so the global
        // TestErrorAppender check passes. See ChangeQuantityCartItemIssueResolverErrorHandlingTest
        // for the resolver-level coverage.
        assertThat(TestErrorAppender.takeLastMessagesContainingMetadataField("faire.cart_item_token"))
            .allSatisfy { assertThat(it.message).contains("Zero quantity") }

        prepackCart.restock()

        assertThat(prepackCart.activeItems()).isEmpty()
    }

    private fun addSoldOutPrepackToCart(): PrepackCart {
        val prepackRetailer = retailerUserTesterFactory.create()
        val prepackBrand = testSetupHelper.createBrand()
        val (prepackProduct, prepackProductOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = prepackBrand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
                ProductVariation("size", "L", type = ProductVariationType.SIZE),
                ProductVariation("size", "XL", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )
        val options = listOf(
            prepackProductOptions.getOption("S"),
            prepackProductOptions.getOption("M"),
            prepackProductOptions.getOption("L"),
            prepackProductOptions.getOption("XL"),
        )
        val prepack = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            prepackProduct,
            options[0],
            options[1],
            options[2],
            options[3],
        )
        prepackRetailer.addPrePackToCart(prepack.token, quantity = 1L)
        for (option in options) {
            testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(0))
        }

        val prepackCart = PrepackCart(prepackRetailer, prepackBrand.token, prepackProduct.token, options)
        assertThat(prepackCart.activeItems()).isEmpty()
        return prepackCart
    }

    private fun PrepackCart.restock() {
        for (option in options) {
            testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(100L))
        }
    }

    private fun PrepackCart.activeItems(): List<CartItemV2> =
        retailer.getCart(brandTokens = listOf(brandToken)).activeItemsForProduct(productToken)

    private data class PrepackCart(
        val retailer: RetailerUserTester,
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val options: List<ProductOptionEvent>,
    )

    private fun CartV2.activeItemsForProduct(productToken: Token<PRODUCT>): List<CartItemV2> =
        brandCarts.flatMap { it.cartItems.values }.filter { it.productToken == productToken.id }

    private fun List<ProductOptionEvent>.getOption(size: String): ProductOptionEvent {
        return single {
            it.variationFieldsByLocale.getValue(LocaleKey.ENGLISH) == VariationFields(styleName = "", styleGroupName = size)
        }
    }
}
