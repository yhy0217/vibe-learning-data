package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.RemoveBrandsFromCartRequest
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.collections.map

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class RemoveBrandsFromCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var removeBrandsFromCartAction: RemoveBrandsFromCartAction

    private lateinit var retailer: RetailerUserTester
    private lateinit var brandTokens: List<Token<BRAND>>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        val brands = (1..2).map { testSetupHelper.createBrand() }
        val products = brands.flatMap { brand ->
            (1..2).map { productBuilderProvider.get().build(brand) }
        }

        brandTokens = brands.map { it.token }
        retailer.addToCart(*products.toTypedArray())
    }

    @Test
    fun `bulk delete brand carts action deletes brand carts`() {
        assertThat(retailer.getCart().brandCarts).hasSize(2)

        assertThat(retailer.removeBrandsFromCart(brandTokens)).isNotNull()
        assertThat(retailer.getCart().brandCarts).isEmpty()
    }

    @Test
    fun `can delete saved for later cart`() {
        retailer.updateBrandCartSavedForLater(brandTokens.first())

        assertThat(retailer.getCart().brandCarts).hasSize(2)

        assertThat(retailer.removeBrandsFromCart(brandTokens)).isNotNull()
        assertThat(retailer.getCart().brandCarts).isEmpty()
    }

    @Test
    fun `deleting an item-level SFL brand cart then re-adding returns item to active cart, not SFL`() {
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

        retailerUser.removeBrandsFromCart(listOf(brand.token))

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
    fun `throws bad request if no brand tokens are provided`() {
        assertThatThrownBy { retailer.removeBrandsFromCart(listOf()) }.isBadRequest("brand_tokens must be provided")
    }

    @Test
    fun `throws not found when called without session`() {
        val request = RemoveBrandsFromCartRequest(brandTokens = brandTokens.map { it.id })
        assertThatThrownBy {
            removeBrandsFromCartAction.removeBrandsFromCart(request)
        }.isNotFound("Retailer not found")
    }
}
