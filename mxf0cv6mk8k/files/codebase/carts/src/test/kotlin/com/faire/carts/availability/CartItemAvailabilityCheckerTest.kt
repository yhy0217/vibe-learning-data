package com.faire.carts.availability

import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartProductOptionForCartRetrievalFixture
import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemAvailabilityCheckerTest {

    @Test
    fun `item with allowSalesWhenOutOfStock returns null`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(allowSalesWhenOutOfStock = true, availableUnits = Quantity(0))))
            .isNull()
    }

    @Test
    fun `item with untracked inventory returns null`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(availableUnits = Untracked))).isNull()
    }

    @Test
    fun `item with zero available units returns OUT_OF_STOCK`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(availableUnits = Quantity(0))))
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `item with negative available units returns OUT_OF_STOCK`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(availableUnits = Quantity(-5))))
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `item with positive available units returns null`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(availableUnits = Quantity(1)))).isNull()
    }

    @Test
    fun `item with sales paused returns OUT_OF_STOCK`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(isSalesPaused = true))).isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `sales paused takes precedence over allowSalesWhenOutOfStock`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(allowSalesWhenOutOfStock = true, isSalesPaused = true)))
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `deleted item returns DELETED`() {
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(isDeleted = true, isSalesPaused = true)))
            .isEqualTo(UnavailableReason.DELETED)
        assertThat(CartItemAvailabilityRules.getUnavailableReason(input(isDeleted = true, availableUnits = Quantity(0))))
            .isEqualTo(UnavailableReason.DELETED)
    }

    @Test
    fun `display soft-deleted item returns null`() {
        assertThat(
            CartItemAvailabilityRules.getUnavailableReason(
                input(
                    isDeleted = true,
                    availableUnits = Quantity(0),
                    merchandisingType = Product.MerchandisingType.DISPLAY,
                ),
            ),
        ).isNull()
    }

    @Test
    fun `detectUnavailableReasons excludes display soft-deleted item`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartItemToken = Token.generate<CART_ITEM>()

        val result = CartItemAvailabilityChecker.detectUnavailableReasons(
            items = listOf(
                CartItemForAvailabilityCheck(
                    cartItemToken = cartItemToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    prepackToken = null,
                ),
            ),
            cartProductsByProductToken = mapOf(
                productToken to CartProductForCartRetrievalFixture.create(
                    token = productToken,
                    merchandisingType = Product.MerchandisingType.DISPLAY,
                ),
            ),
            cartProductOptionsByProductOptionToken = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    isDeleted = true,
                    availableUnits = Quantity(0),
                ),
            ),
            prepacksByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `detectUnavailableReasons flags non-display soft-deleted item`() {
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val cartItemToken = Token.generate<CART_ITEM>()

        val result = CartItemAvailabilityChecker.detectUnavailableReasons(
            items = listOf(
                CartItemForAvailabilityCheck(
                    cartItemToken = cartItemToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    prepackToken = null,
                ),
            ),
            cartProductsByProductToken = mapOf(
                productToken to CartProductForCartRetrievalFixture.create(token = productToken),
            ),
            cartProductOptionsByProductOptionToken = mapOf(
                productOptionToken to CartProductOptionForCartRetrievalFixture.create(
                    token = productOptionToken,
                    isDeleted = true,
                ),
            ),
            prepacksByToken = mapOf(),
        )

        assertThat(result).containsEntry(cartItemToken, UnavailableReason.DELETED)
    }

    @Test
    fun `prepack with every size in stock returns null`() {
        assertThat(
            CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Quantity(4)), prepackItem(Quantity(10)))),
        )
            .isNull()
    }

    @Test
    fun `prepack with one size at zero returns OUT_OF_STOCK even when other sizes have plenty`() {
        assertThat(
            CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Quantity(0)), prepackItem(Quantity(100)))),
        )
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `prepack with a size below one pack returns OUT_OF_STOCK`() {
        val result = CartItemAvailabilityChecker.getPrepackUnavailableReason(
            prepackInput(prepackItem(Quantity(1), quantityPerPack = 2L), prepackItem(Quantity(100))),
        )

        assertThat(result).isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `prepack with stock for exactly one pack returns null`() {
        val result = CartItemAvailabilityChecker.getPrepackUnavailableReason(
            prepackInput(prepackItem(Quantity(2), quantityPerPack = 2L), prepackItem(Quantity(100))),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `prepack with negative available units returns OUT_OF_STOCK`() {
        assertThat(
            CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Quantity(-3)), prepackItem(Quantity(100)))),
        )
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `untracked size does not limit the prepack`() {
        assertThat(CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Untracked), prepackItem(Quantity(10)))))
            .isNull()
    }

    @Test
    fun `untracked size does not hide a sold-out size`() {
        assertThat(CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Untracked), prepackItem(Quantity(0)))))
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `prepack with every size untracked returns null`() {
        assertThat(CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Untracked), prepackItem(Untracked))))
            .isNull()
    }

    @Test
    fun `sold-out prepack of a product that allows sales when out of stock returns null`() {
        val result = CartItemAvailabilityChecker.getPrepackUnavailableReason(
            prepackInput(prepackItem(Quantity(0)), allowSalesWhenOutOfStock = true),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `sold-out display prepack returns null`() {
        val result = CartItemAvailabilityChecker.getPrepackUnavailableReason(
            prepackInput(prepackItem(Quantity(0)), merchandisingType = Product.MerchandisingType.DISPLAY),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `prepack with no active sizes returns null`() {
        assertThat(CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput())).isNull()
    }

    @Test
    fun `in-stock prepack of a sales paused product returns OUT_OF_STOCK`() {
        assertThat(CartItemAvailabilityChecker.getPrepackUnavailableReason(prepackInput(prepackItem(Quantity(10)), isSalesPaused = true)))
            .isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    @Test
    fun `in-stock prepack with a sales paused size returns OUT_OF_STOCK`() {
        val result = CartItemAvailabilityChecker.getPrepackUnavailableReason(
            prepackInput(prepackItem(Quantity(10), isSalesPaused = true), prepackItem(Quantity(10))),
        )

        assertThat(result).isEqualTo(UnavailableReason.OUT_OF_STOCK)
    }

    private fun prepackItem(
        availableUnits: InventoryQuantity,
        isSalesPaused: Boolean = false,
        quantityPerPack: Long = 1L,
    ): PrepackForAvailabilityCheck.Item = PrepackForAvailabilityCheck.Item(
        availableUnits = availableUnits,
        isSalesPaused = isSalesPaused,
        quantityPerPack = quantityPerPack,
    )

    private fun prepackInput(
        vararg items: PrepackForAvailabilityCheck.Item,
        allowSalesWhenOutOfStock: Boolean = false,
        isSalesPaused: Boolean = false,
        merchandisingType: Product.MerchandisingType? = null,
    ): CartItemAvailabilityChecker.PrepackAvailabilityData = CartItemAvailabilityChecker.PrepackAvailabilityData(
        prepack = PrepackForAvailabilityCheck(items = items.toList()),
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        isSalesPaused = isSalesPaused,
        merchandisingType = merchandisingType,
    )

    private fun input(
        isDeleted: Boolean = false,
        allowSalesWhenOutOfStock: Boolean = false,
        availableUnits: InventoryQuantity = Quantity(10),
        isSalesPaused: Boolean = false,
        merchandisingType: Product.MerchandisingType? = null,
    ): CartItemAvailabilityRules.CartItemAvailabilityData {
        return CartItemAvailabilityRules.CartItemAvailabilityData(
            isDeleted = isDeleted,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            availableUnits = availableUnits,
            isSalesPaused = isSalesPaused,
            merchandisingType = merchandisingType,
        )
    }
}
