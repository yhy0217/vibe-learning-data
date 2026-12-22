package com.faire.carts.producers

import com.faire.carts.CartProductOptionForCartUpdateFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.restrictions.PreorderRestrictionChecker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdatePreorderRestrictionsProducerTest {
    private val preorderRestrictionChecker = mockk<PreorderRestrictionChecker>()
    private val producer = CartUpdatePreorderRestrictionsProducer(preorderRestrictionChecker)

    private val cartRetailer = CartRetailerFixture.create()
    private val productOption = CartProductOptionForCartUpdateFixture.create()
    private val cartItems = listOf(UpdateRequestCartItem(productOptionToken = productOption.token, quantity = 1L))
    private val productData = CartUpdateProductData(
        productOptionTokenToProductOption = mapOf(productOption.token to productOption),
        productTokenToProduct = mapOf(),
    )

    @Test
    fun `returns the verified marker when preorder restrictions pass`() {
        every {
            preorderRestrictionChecker.verifyRestrictions(
                cartRetailer = cartRetailer,
                cartItems = cartItems,
                productOptionTokenToProductOption = productData.productOptionTokenToProductOption,
            )
        } returns Unit

        val result = producer.produces(context(), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdatePreorderRestrictionsVerified)
    }

    @Test
    fun `propagates a preorder restriction violation for a retailer cart`() {
        val violation = IllegalArgumentException("preorder")
        every {
            preorderRestrictionChecker.verifyRestrictions(
                cartRetailer = cartRetailer,
                cartItems = cartItems,
                productOptionTokenToProductOption = productData.productOptionTokenToProductOption,
            )
        } throws violation

        assertThatThrownBy { producer.produces(context(), cartItems, productData) }.isSameAs(violation)
    }

    @Test
    fun `skips preorder restrictions for a brand invoice`() {
        val result = producer.produces(context(isForBrandInvoice = true), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdatePreorderRestrictionsVerified)
    }

    @Test
    fun `skips preorder restrictions for a purchase order`() {
        val result = producer.produces(context(isForPurchaseOrder = true), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdatePreorderRestrictionsVerified)
    }

    @Test
    fun `skips preorder restrictions when the updating user bypasses the preorder view filter`() {
        val result = producer.produces(context(bypassPreorderViewFilter = true), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdatePreorderRestrictionsVerified)
    }

    private fun context(
        isForBrandInvoice: Boolean = false,
        isForPurchaseOrder: Boolean = false,
        bypassPreorderViewFilter: Boolean = false,
    ): CartUpdateContext = CartUpdateContext(
        cartRetailer = cartRetailer,
        isForBrandInvoice = isForBrandInvoice,
        isForPurchaseOrder = isForPurchaseOrder,
        bypassPreorderViewFilter = bypassPreorderViewFilter,
    )
}
