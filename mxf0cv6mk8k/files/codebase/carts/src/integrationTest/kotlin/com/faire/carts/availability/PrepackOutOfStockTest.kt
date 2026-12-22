package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.CalculatedOrderStub
import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbProductPrepackFlattenedTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.FakeInternalOrderCalculatorServiceApi
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UNITS_PER_SIZE_PER_PACK = 2L
private const val PLENTY_OF_STOCK = 100L

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PrepackOutOfStockTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internalOrderCalculatorServiceApi: FakeInternalOrderCalculatorServiceApi

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var sizeS: ProductOptionEvent
    private lateinit var sizeM: ProductOptionEvent
    private lateinit var prepack: ProductCollectionEvent

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        val (prepackProduct, options) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 10_00L,
        )
        product = prepackProduct
        sizeS = options[0]
        sizeM = options[1]
        prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            productToken = product.token,
            brandToken = brand.token,
            productOption1 = sizeS,
            productOption2 = sizeM,
            quantityForItem1 = UNITS_PER_SIZE_PER_PACK,
            quantityForItem2 = UNITS_PER_SIZE_PER_PACK,
        )
    }

    @Test
    fun `sold-out prepack is removed from the cart, the summary, and every size on acknowledge`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))

        val brandCart = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single()
        assertThat(brandCart.cartItems.values).noneMatch { it.productToken == product.token.id }
        val removedPrepack = brandCart.removedCartItems.values.single { it.productToken == product.token.id }
        with(removedPrepack) {
            assertThat(type).isEqualTo(CartItemV2.Type.PREPACK)
            assertThat(itemUpdates.map { it.reason }).containsExactly(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
            assertThat(itemUpdates.single().cta).isNull()
        }

        calculatedOrderStub.stubEmptyCalculatedOrder(retailerToken = retailer.retailerToken)
        retailer.getCartSummary(brandTokens = listOf(brand.token.id))
        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.mainCartItems).isEmpty()

        retailer.acknowledgeCartItemUpdates(removedPrepack.token!!.toToken<CART_ITEM>())

        assertThat(prepackCartItemQuantities()).containsOnly(0L)
        val brandCartsAfterAcknowledge = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts
        assertThat(brandCartsAfterAcknowledge.flatMap { it.removedCartItems.values + it.cartItems.values })
            .noneMatch { it.productToken == product.token.id }
    }

    @Test
    fun `prepack with stock for fewer packs than in the cart but at least one is not out of stock`() {
        retailer.addPrePackToCart(prepack.token, quantity = 2L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(UNITS_PER_SIZE_PER_PACK))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))

        assertThat(prepackItemUpdateReasons()).doesNotContain(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    @Test
    fun `soft-deleted sold-out size does not make the prepack out of stock`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        testSetupHelper.updateProductOption(sizeS.token) {
            it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        assertThat(prepackItemUpdateReasons()).doesNotContain(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    @Test
    fun `untracked size neither makes the prepack out of stock nor counts as zero`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Untracked)
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))

        assertPrepackStaysActive()
    }

    @Test
    fun `sold-out prepack of a product that allows sales when out of stock is not out of stock`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.updateProduct(product.token) { it.copy(allowSalesWhenOutOfStock = true) }
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(0))

        assertPrepackStaysActive()
    }

    @Test
    fun `sales paused size makes the in-stock prepack out of stock`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        testSetupHelper.updateProductOption(sizeM.token) { it.copy(state = Product.State.SALES_PAUSED) }

        assertThat(prepackItemUpdateReasons()).contains(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    @Test
    fun `prepack whose sizes are all soft-deleted is not judged out of stock`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(0))
        for (size in listOf(sizeS, sizeM)) {
            testSetupHelper.updateProductOption(size.token) { it.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED) }
        }

        assertPrepackStaysActive()
    }

    @Test
    fun `prepack missing from the flattened table is judged from the normalized tables`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        deleteFlattened()

        assertThat(prepackItemUpdateReasons()).contains(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    @Test
    fun `in-stock prepack missing from the flattened table stays in the cart`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        deleteFlattened()

        assertPrepackStaysActive()
    }

    @Test
    fun `reads the flattened row when the flattened read is turned on`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        dropSoldOutSizeFromFlattened()

        assertPrepackStaysActive()
    }

    @Test
    fun `reads the normalized tables when the flattened read is turned off`() {
        retailer.addPrePackToCart(prepack.token, quantity = 1L)
        testSetupHelper.setProductOptionAvailableQuantity(sizeS, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(sizeM, InventoryQuantity.Quantity(PLENTY_OF_STOCK))
        dropSoldOutSizeFromFlattened()
        settingsMutator.writeSingleValue(LIVE_OOS_CART_ITEMS_PREPACK_261117, false)

        assertThat(prepackItemUpdateReasons()).contains(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    private fun dropSoldOutSizeFromFlattened() {
        transactor.callPrimary { session ->
            val dbFlattened = session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, prepack.token)
            }.uniqueResult()!!
            dbFlattened.cartPrepackStructure = dbFlattened.cartPrepackStructure.copy(
                items = dbFlattened.cartPrepackStructure.items.filterNot { it.productOptionToken == sizeS.token },
            )
            session.update(dbFlattened)
        }
    }

    private fun deleteFlattened() {
        transactor.callPrimary { session ->
            val dbFlattened = session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                addEq(productCollections.token, prepack.token)
            }.uniqueResult()!!
            session.delete(dbFlattened)
        }
    }

    private fun assertPrepackStaysActive() {
        val brandCarts = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts
        assertThat(brandCarts.flatMap { it.cartItems.values }).anyMatch { it.productToken == product.token.id }
        assertThat(brandCarts.flatMap { it.removedCartItems.values }).noneMatch { it.productToken == product.token.id }
        assertThat(prepackItemUpdateReasons()).doesNotContain(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    private fun prepackItemUpdateReasons(): List<CartItemIssue.Reason?> {
        return retailer.getCart(brandTokens = listOf(brand.token)).brandCarts
            .flatMap { it.cartItems.values + it.removedCartItems.values }
            .filter { it.productToken == product.token.id }
            .flatMap { it.itemUpdates }
            .map { it.reason }
    }

    private fun prepackCartItemQuantities(): List<Long> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.getItemsByProductCollectionToken(session, retailer.cartToken, listOf(prepack.token))
                .map { it.quantity }
        }
    }
}
