package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class FilterBrandsInActiveCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `retailers can filter to brands in their cart`() {
        val brandTokens = List(2) { testSetupHelper.createBrand().token }
        val products = brandTokens.map { testSetupHelper.publishProduct(brandToken = it) }
        val productOptions = products.map { testSetupHelper.createProductOption(productToken = it.token) }

        assertThat(retailerUser.filterBrandsInActiveCart(brandTokens).brandTokens).isEmpty()

        retailerUser.addToCart(products.first(), productOptions.first())

        assertThat(retailerUser.filterBrandsInActiveCart(brandTokens).brandTokens).containsExactly(brandTokens.first().id)

        retailerUser.addToCart(products.last(), productOptions.last())

        assertThat(retailerUser.filterBrandsInActiveCart(brandTokens).brandTokens)
            .containsExactlyInAnyOrderElementsOf(brandTokens.map { it.id })

        assertThat(retailerUser.filterBrandsInActiveCart(listOf(brandTokens.last())).brandTokens)
            .containsExactly(brandTokens.last().id)

        retailerUser.checkoutCart(brandTokens)

        assertThat(retailerUser.filterBrandsInActiveCart(brandTokens).brandTokens).isEmpty()
    }

    @Test
    fun `does not return brand when its only cart item has quantity zero`() {
        val brandToken = testSetupHelper.createBrand().token
        val product = testSetupHelper.publishProduct(brandToken = brandToken)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption)
        assertThat(retailerUser.filterBrandsInActiveCart(listOf(brandToken)).brandTokens)
            .containsExactly(brandToken.id)

        val cartItemToken = retailerUser.getCart().getAllCartItems().single().token!!.toToken<CART_ITEM>()
        retailerUser.updateCart(cartItemToken, 0L)

        assertThat(retailerUser.filterBrandsInActiveCart(listOf(brandToken)).brandTokens).isEmpty()
    }

    @Test
    fun `filtering brands in cart with no tokens is a bad request`() {
        assertThatThrownBy { retailerUser.filterBrandsInActiveCart(listOf()) }
            .isBadRequest("Must provide at least one brand token")
    }
}
