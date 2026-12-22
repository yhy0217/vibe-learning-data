package com.faire.carts

import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.shipments.CartItemForShippingCostEstimation
import com.faire.shipments.cost.BrandAndShippingWindow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandCartItemsHashServiceTest {
    private val cartItemsHashService = BrandCartItemsHashService()

    private val brandToken1 = "b_1"
    private val brandToken2 = "b_2"

    private val cartToken1 = "c_1"
    private val cartToken2 = "c_2"

    private val cartItemToken1 = "ci_1"
    private val cartItemToken2 = "ci_2"
    private val cartItemToken3 = "ci_3"
    private val cartItemToken4 = "ci_4"

    private val productToken1 = "p_1"
    private val productToken2 = "p_2"
    private val productToken4 = "p_3"
    private val productToken3 = "p_4"

    private val productOptionToken1 = "po_1"
    private val productOptionToken2 = "po_2"
    private val productOptionToken3 = "po_3"
    private val productOptionToken4 = "po_4"

    private val cartItem1 = CartItemForShippingCostEstimation(
        token = cartItemToken1.toToken(),
        brandToken = brandToken1.toToken(),
        cartToken = cartToken1.toToken(),
        product = productToken1.toToken(),
        productOptionToken = productOptionToken1.toToken(),
        quantity = 1L,
        shippingWindow = ShippingWindow(1234567890L.toDateTime(), 0),
    )

    private val cartItem2 = CartItemForShippingCostEstimation(
        token = cartItemToken2.toToken(),
        brandToken = brandToken1.toToken(),
        cartToken = cartToken1.toToken(),
        product = productToken2.toToken(),
        productOptionToken = productOptionToken2.toToken(),
        quantity = 5L,
        shippingWindow = ShippingWindow(1234569890L.toDateTime(), 7),
    )

    private val cartItem3 = CartItemForShippingCostEstimation(
        token = cartItemToken3.toToken(),
        brandToken = brandToken1.toToken(),
        cartToken = cartToken1.toToken(),
        product = productToken3.toToken(),
        productOptionToken = productOptionToken3.toToken(),
        quantity = 10L,
        shippingWindow = ShippingWindow(1234567890L.toDateTime(), 0),
    )

    private val cartItem4 = CartItemForShippingCostEstimation(
        token = cartItemToken4.toToken(),
        brandToken = brandToken2.toToken(),
        cartToken = cartToken2.toToken(),
        product = productToken4.toToken(),
        productOptionToken = productOptionToken4.toToken(),
        quantity = 10L,
        shippingWindow = ShippingWindow(1234567890L.toDateTime(), 0),
    )

    @Test
    fun `cart item identifier is calculated correctly`() {
        val cartItemHashIdentifier = cartItem1.toCartItemHashIdentifier()

        val expectedHash = "ci_1:po_1:1:1234567890:0"

        assertThat(cartItemHashIdentifier.toString()).isEqualTo(expectedHash)
    }

    @Test
    fun `cart items hash is calculated correctly for one cart item`() {
        // calculated with external tool
        val expectedHash = "2f72cdc92350943b7797edf60ee0a8489990a2fa7ea5779134b46440aca91030"

        val result = cartItemsHashService.getBrandCartItemsHashPerShippingWindow(listOf(cartItem1))
        val hash = result[BrandAndShippingWindow(cartItem1.brandToken, cartItem1.shippingWindow)]
        assertThat(hash).isEqualTo(expectedHash)
    }

    @Test
    fun `cart items hash is calculated correctly for many cart items, some with the same shipping window`() {
        // calculated with external tool
        val expectedHash1 = "8da9296b3f169366a68efa5b0129dfb31057db22d106714a2205ba7e3778f375"
        val expectedHash2 = "d8652718252e77ac52be537b2bdb371b4aa457043af36884cb14c6fcc2035909"
        val expectedHash4 = "de389b5ceff6a5b58676b827795a595e8d63adc6da660c90a2ab807200140734"

        val result =
            cartItemsHashService.getBrandCartItemsHashPerShippingWindow(listOf(cartItem1, cartItem2, cartItem3, cartItem4))
        val hash1 = result[BrandAndShippingWindow(cartItem1.brandToken, cartItem1.shippingWindow)]
        val hash2 = result[BrandAndShippingWindow(cartItem2.brandToken, cartItem2.shippingWindow)]
        val hash3 = result[BrandAndShippingWindow(cartItem3.brandToken, cartItem3.shippingWindow)]
        val hash4 = result[BrandAndShippingWindow(cartItem4.brandToken, cartItem4.shippingWindow)]

        assertThat(hash1).isEqualTo(expectedHash1)
        assertThat(hash2).isEqualTo(expectedHash2)
        assertThat(hash3).isEqualTo(hash1)
        assertThat(hash4).isEqualTo(expectedHash4)
    }

    @Test
    fun `cart level hash matches the single window hash for a single cart item`() {
        val expectedHash = "2f72cdc92350943b7797edf60ee0a8489990a2fa7ea5779134b46440aca91030"

        assertThat(cartItemsHashService.getBrandCartItemsHash(listOf(cartItem1))).isEqualTo(expectedHash)
    }

    @Test
    fun `cart level hash changes when a cart item quantity changes`() {
        val originalHash = cartItemsHashService.getBrandCartItemsHash(listOf(cartItem1, cartItem2))
        val updatedHash =
            cartItemsHashService.getBrandCartItemsHash(listOf(cartItem1, cartItem2.copy(quantity = 6L)))

        assertThat(updatedHash).isNotEqualTo(originalHash)
    }

    @Test
    fun `cart level hash is independent of cart item ordering`() {
        val hash = cartItemsHashService.getBrandCartItemsHash(listOf(cartItem1, cartItem2, cartItem3))
        val reorderedHash = cartItemsHashService.getBrandCartItemsHash(listOf(cartItem3, cartItem1, cartItem2))

        assertThat(reorderedHash).isEqualTo(hash)
    }
}
