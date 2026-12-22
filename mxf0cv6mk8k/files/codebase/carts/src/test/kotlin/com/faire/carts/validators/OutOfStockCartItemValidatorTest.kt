package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class OutOfStockCartItemValidatorTest {
    private val validator = OutOfStockCartItemValidator(mockk<CartItemIssueBuilder>())

    @Test
    fun `does not match zero stock when product allows sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = 1,
                    availableUnits = 0,
                    allowSalesWhenOutOfStock = true,
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `matches zero stock when product does not allow sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = 1,
                    availableUnits = 0,
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `matches when product sales are paused even if product allows sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = 1,
                    availableUnits = 0,
                    allowSalesWhenOutOfStock = true,
                    productIsSalesPaused = true,
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `matches when option sales are paused even if product allows sales when out of stock`() {
        assertThat(
            validator.match(
                cartItem = CartItemForValidationFixture.create(
                    quantity = 1,
                    availableUnits = 0,
                    allowSalesWhenOutOfStock = true,
                    productOptionIsSalesPaused = true,
                ),
                retailer = null,
            ),
        ).isTrue()
    }
}
