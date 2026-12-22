package com.faire.carts.validators

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class OpenSizingCartItemGroupingTest {
    private val productToken = Token.generate<PRODUCT>()
    private val shipWindowA = ShippingWindow(1234567890L.toDateTime(), 7)
    private val shipWindowB = ShippingWindow(1234569890L.toDateTime(), 7)

    private fun productOption(token: Token<PRODUCT_OPTION>, expectedShipWindow: ShippingWindow?): CartProductOptionForCartUpdate =
        CartProductOptionForCartUpdate(
            token = token,
            name = null,
            productToken = productToken,
            brandToken = Token.generate(),
            styleName = "S",
            englishStyleName = "S",
            orderabilityType = null,
            isPreorder = false,
            expectedShipWindow = expectedShipWindow,
            isDeleted = false,
            lifecycleState = null,
            hasTesters = false,
            isForSale = true,
            tariffCode = null,
            predictedTariffCode = null,
            prices = listOf(),
        )

    @Test
    fun `isOpenSizingRequestItem returns false when the product option is missing from the map`() {
        val result = OpenSizingCartItemGrouping.isOpenSizingRequestItem(
            UpdateRequestCartItem(productOptionToken = Token.generate(), quantity = 1L),
            productOptionTokenToProductOptions = mapOf(),
            productTokenToProducts = mapOf(),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `groupKeyForRequestItemWithShipWindow keys options with different ship windows separately`() {
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val productOptionTokenToProductOptions = mapOf(
            optionA to productOption(optionA, shipWindowA),
            optionB to productOption(optionB, shipWindowB),
        )
        val styleKeys = mapOf(optionA to STYLE_KEY, optionB to STYLE_KEY)

        val keyA = OpenSizingCartItemGrouping.groupKeyForRequestItemWithShipWindow(
            UpdateRequestCartItem(productOptionToken = optionA, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )
        val keyB = OpenSizingCartItemGrouping.groupKeyForRequestItemWithShipWindow(
            UpdateRequestCartItem(productOptionToken = optionB, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )

        assertThat(keyA).isNotEqualTo(keyB)
        assertThat(keyA.shippingWindow).isEqualTo(shipWindowA)
        assertThat(keyB.shippingWindow).isEqualTo(shipWindowB)
    }

    @Test
    fun `groupKeyForRequestItemWithShipWindow keys options with the same ship window together`() {
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val productOptionTokenToProductOptions = mapOf(
            optionA to productOption(optionA, shipWindowA),
            optionB to productOption(optionB, shipWindowA),
        )
        val styleKeys = mapOf(optionA to STYLE_KEY, optionB to STYLE_KEY)

        val keyA = OpenSizingCartItemGrouping.groupKeyForRequestItemWithShipWindow(
            UpdateRequestCartItem(productOptionToken = optionA, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )
        val keyB = OpenSizingCartItemGrouping.groupKeyForRequestItemWithShipWindow(
            UpdateRequestCartItem(productOptionToken = optionB, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )

        assertThat(keyA).isEqualTo(keyB)
    }

    @Test
    fun `groupKeyForRequestItem (without ship window) ignores ship window, unlike the shipWindow-aware variant`() {
        val optionA = Token.generate<PRODUCT_OPTION>()
        val optionB = Token.generate<PRODUCT_OPTION>()
        val productOptionTokenToProductOptions = mapOf(
            optionA to productOption(optionA, shipWindowA),
            optionB to productOption(optionB, shipWindowB),
        )
        val styleKeys = mapOf(optionA to STYLE_KEY, optionB to STYLE_KEY)

        val keyA = OpenSizingCartItemGrouping.groupKeyForRequestItem(
            UpdateRequestCartItem(productOptionToken = optionA, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )
        val keyB = OpenSizingCartItemGrouping.groupKeyForRequestItem(
            UpdateRequestCartItem(productOptionToken = optionB, quantity = 1L),
            productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeys,
        )

        assertThat(keyA).isEqualTo(keyB)
        assertThat(keyA.shippingWindow).isNull()
    }
}

private const val STYLE_KEY = "Color=Red"
