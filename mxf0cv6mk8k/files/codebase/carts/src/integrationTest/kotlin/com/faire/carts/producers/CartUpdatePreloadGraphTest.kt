package com.faire.carts.producers

import com.faire.api.isBadRequest
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.ProductCustomization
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
internal class CartUpdatePreloadGraphTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var graph: CartUpdatePreloadGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `preloads the resolved cart items, context and product data for an update by cart item token`() {
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)
        val option = product.options.single()
        val cartItemToken = retailerUser.addToCart(product).getSingleCartItem().token!!.toToken<CART_ITEM>()

        val preloaded = produce(CartItemForUpdate(token = cartItemToken.id, quantity = 3L))

        val cartItemToModify = preloaded.cartItemsToModify.single()
        assertThat(cartItemToModify.token).isEqualTo(cartItemToken)
        assertThat(cartItemToModify.productOptionToken).isEqualTo(option.token)
        assertThat(cartItemToModify.quantity).isEqualTo(3L)
        assertThat(preloaded.context.cartRetailer?.token).isEqualTo(retailerUser.retailerToken)
        assertThat(preloaded.context.isForBrandInvoice).isFalse()
        assertThat(preloaded.productData.productOptionTokenToProductOption.keys).containsExactly(option.token)
        assertThat(preloaded.brandTokens.brandTokens).containsExactly(brand.token)
    }

    @Test
    fun `fails with the prepack error when an option that is only sold in a prepack is added on its own`() {
        val brand = testSetupHelper.createBrand()
        val (product, productOptions) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)
        val option = productOptions.first()

        assertThatThrownBy {
            produce(
                CartItemForUpdate(
                    brandToken = brand.token.id,
                    productToken = product.token.id,
                    productOptionToken = option.token.id,
                    quantity = 1L,
                ),
            )
        }.isBadRequest(prepackOnlyMessage(option))
    }

    @Test
    fun `fails with the prepack error before the required customization error`() {
        val brand = testSetupHelper.createBrand()
        val (product, productOptions) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)
        val option = productOptions.first()
        val customizedProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductCustomization(ProductCustomization(required = true))
            .build(brand)

        assertThatThrownBy {
            produce(
                customizedProduct.toCartItemForUpdate(quantity = 1L),
                CartItemForUpdate(
                    brandToken = brand.token.id,
                    productToken = product.token.id,
                    productOptionToken = option.token.id,
                    quantity = 1L,
                ),
            )
        }.isBadRequest(prepackOnlyMessage(option))
    }

    private fun produce(vararg cartItemsForUpdate: CartItemForUpdate): CartUpdatePreloadedInputs {
        return retailerUser.inSession {
            graph.produces(
                CartUpdateRequest(
                    cartToken = retailerUser.cartToken,
                    cartItemsForUpdate = cartItemsForUpdate.toList(),
                    brandCartsForUpdate = listOf(),
                    requestedShipDates = mapOf(),
                    isForBrandInvoice = false,
                ),
            )
        }
    }

    private fun prepackOnlyMessage(option: ProductOptionEvent): String =
        "Product option ${option.name} (${option.token}) must be added as part of a prepack"
}
