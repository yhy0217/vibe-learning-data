package com.faire.carts.producers

import com.faire.carts.CartProductForCartUpdateFixture
import com.faire.carts.CartProductOptionForCartUpdateFixture
import com.faire.carts.UpdateCartValidator
import com.faire.carts.UpdateRequestCartItem
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateRequiredCustomizationsProducerTest {
    private val updateCartValidator = mockk<UpdateCartValidator>()
    private val producer = CartUpdateRequiredCustomizationsProducer(updateCartValidator)

    private val product = CartProductForCartUpdateFixture.create()
    private val productOption = CartProductOptionForCartUpdateFixture.create(productToken = product.token)
    private val cartItems = listOf(UpdateRequestCartItem(productOptionToken = productOption.token, quantity = 1L))
    private val productData = CartUpdateProductData(
        productOptionTokenToProductOption = mapOf(productOption.token to productOption),
        productTokenToProduct = mapOf(product.token to product),
    )

    @Test
    fun `returns the verified marker when required customizations are answered`() {
        every {
            updateCartValidator.validateRequiredCustomizations(
                products = productData.productTokenToProduct.values,
                cartItems = cartItems,
                productOptionTokenToProductOptions = productData.productOptionTokenToProductOption,
            )
        } returns Unit

        val result = producer.produces(context(), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdateRequiredCustomizationsVerified)
    }

    @Test
    fun `propagates a missing required customization`() {
        val violation = IllegalArgumentException("missing customization")
        every {
            updateCartValidator.validateRequiredCustomizations(
                products = productData.productTokenToProduct.values,
                cartItems = cartItems,
                productOptionTokenToProductOptions = productData.productOptionTokenToProductOption,
            )
        } throws violation

        assertThatThrownBy { producer.produces(context(), cartItems, productData) }.isSameAs(violation)
    }

    @Test
    fun `skips required customizations for a brand invoice`() {
        val result = producer.produces(context(isForBrandInvoice = true), cartItems, productData)

        assertThat(result).isEqualTo(CartUpdateRequiredCustomizationsVerified)
    }

    private fun context(isForBrandInvoice: Boolean = false): CartUpdateContext = CartUpdateContext(
        cartRetailer = null,
        isForBrandInvoice = isForBrandInvoice,
        isForPurchaseOrder = false,
        bypassPreorderViewFilter = false,
    )
}
