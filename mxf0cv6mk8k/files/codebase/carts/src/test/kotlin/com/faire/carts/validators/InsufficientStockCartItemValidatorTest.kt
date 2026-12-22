package com.faire.carts.validators

import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val AVAILABLE_UNITS = 5L
private const val REQUESTED_QUANTITY_EXCEEDING_STOCK = 20L

@TagProductArea(ProductArea.CART)
internal class InsufficientStockCartItemValidatorTest {
    private val settings = mockk<Settings> {
        every { get(any<Token<BRAND>>(), ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) } returns true
    }
    private val validator = InsufficientStockCartItemValidator(mockk<CartItemIssueBuilder>(), settings)

    @Test
    fun `does not match when requested quantity exceeds stock if product allows sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = REQUESTED_QUANTITY_EXCEEDING_STOCK,
                    availableUnits = AVAILABLE_UNITS,
                    allowSalesWhenOutOfStock = true,
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `matches when requested quantity exceeds stock and product does not allow sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = REQUESTED_QUANTITY_EXCEEDING_STOCK,
                    availableUnits = AVAILABLE_UNITS,
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `does not match a prepack item when the brand's pack-level stock setting is on`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = REQUESTED_QUANTITY_EXCEEDING_STOCK,
                    availableUnits = AVAILABLE_UNITS,
                    isPrePack = true,
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `matches a prepack item per size when the brand's pack-level stock setting is off`() {
        every { settings.get(any<Token<BRAND>>(), ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) } returns false

        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = REQUESTED_QUANTITY_EXCEEDING_STOCK,
                    availableUnits = AVAILABLE_UNITS,
                    isPrePack = true,
                ),
                retailer = null,
            ),
        ).isTrue()
    }
}
