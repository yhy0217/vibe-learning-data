package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolutionRemovalBrandCartFlagTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prepackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()

        autoResolutionTaskConfigWriter.createSyncConfig()
    }

    @Test
    @RunJobs
    fun `flag is set when standard cart items are auto removed`() {
        val products = List(2) { productBuilderProvider.get().build(brand) }
        val brandCartToken = retailer.addToCart(*products.toTypedArray()).getSingleBrandCartToken()

        testSetupHelper.updateProduct(products.first().token) { it.copy(minOrderQuantity = 100L) }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isFalse()

        clock.advance(1L, TimeUnit.HOURS)
        testSetupHelper.updateProduct(products.last().token) { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `flag is set when prepack cart items are auto removed`() {
        val standardProduct = productBuilderProvider.get().build(brand)
        val prepackProduct = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "Size", variationValue = "L")
            .addProductOptionVariant(variationName = "Size", variationValue = "M")
            .build(brand)
        val prepackToken = prepackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.getOption("L"),
            productOption2 = prepackProduct.getOption("M"),
        ).token

        val brandCartToken = retailer.addToCart(standardProduct).getSingleBrandCartToken()
        retailer.addPrePackToCart(prepackToken)

        testSetupHelper.updateProduct(standardProduct.token) { it.copy(minOrderQuantity = 100L) }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isFalse()

        clock.advance(1L, TimeUnit.HOURS)
        testSetupHelper.updateProductCollection(prepackToken) { it.copy(state = ProductCollection.State.DELETED) }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isTrue()
    }

    @Test
    @RunJobs
    fun `marking the last removal item as deletable clears the flag`() {
        val products = List(2) { productBuilderProvider.get().build(brand) }
        val cart = retailer.addToCart(*products.toTypedArray())
        val brandCartToken = cart.getSingleBrandCartToken()
        val cartItemTokens = cart.getAllCartItems().map { it.token!!.toToken<CART_ITEM>() }

        for (product in products) {
            testSetupHelper.updateProduct(product.token) { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) }
        }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isTrue()

        retailer.acknowledgeCartItemUpdates(cartItemTokens.first())
        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isTrue()

        retailer.acknowledgeCartItemUpdates(cartItemTokens.last())
        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isFalse()
    }

    @Test
    @RunJobs
    fun `marking the entire brand cart as deletable clears the flag`() {
        val products = List(2) { productBuilderProvider.get().build(brand) }
        val brandCartToken = retailer.addToCart(*products.toTypedArray()).getSingleBrandCartToken()

        for (product in products) {
            testSetupHelper.updateProduct(product.token) { it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED) }
        }
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isTrue()

        retailer.removeBrandsFromCart(listOf(brand.token))
        assertThat(getHasActiveRemovedResolutionFlag(brandCartToken)).isFalse()
    }

    private fun getHasActiveRemovedResolutionFlag(brandCartToken: Token<BRAND_CART>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.token, brandCartToken)

                project(brandCarts.hasActiveRemovalResolution)
            }.uniqueResult()
        } ?: false
    }
}
