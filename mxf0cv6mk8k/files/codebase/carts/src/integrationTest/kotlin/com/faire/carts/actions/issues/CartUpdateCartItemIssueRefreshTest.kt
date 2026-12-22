package com.faire.carts.actions.issues

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.ForceRefreshCartJob
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartUpdateCartItemIssueRefreshTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `publishes a targeted refresh of the changed cart items, including removed ones, after the update commits`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val removedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val removedOption = testSetupHelper.createProductOption(productToken = removedProduct.token)
        val editedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val editedOption = testSetupHelper.createProductOption(productToken = editedProduct.token)
        val untouchedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val untouchedOption = testSetupHelper.createProductOption(productToken = untouchedProduct.token)
        retailerUser.addToCart(removedProduct, removedOption)
        retailerUser.addToCart(untouchedProduct, untouchedOption)
        val cartItems = retailerUser.addToCart(editedProduct, editedOption).getAllCartItems()
        val removedItem = cartItems.single { it.productOptionToken == removedOption.token.id }
        val editedItem = cartItems.single { it.productOptionToken == editedOption.token.id }
        jobPublisher.clearAllJobs()

        retailerUser.updateCart(listOf(removedItem.copy(quantity = 0L), editedItem.copy(quantity = 3L)))

        val refresh = jobPublisher.takePublishedJobs<ForceRefreshCartJob>().single()
        assertThat(refresh.cartToken).isEqualTo(retailerUser.cartToken)
        assertThat(refresh.brandCartToken!!.id).isEqualTo(retailerUser.getCart().brandCarts.single().token)
        assertThat(refresh.cartItemTokens).containsExactlyInAnyOrder(
            removedItem.token!!.toToken<CART_ITEM>(),
            editedItem.token!!.toToken<CART_ITEM>(),
        )
        assertThat(refresh.enqueuedAt).isEqualTo(clock.currentDateTime())
    }
}
