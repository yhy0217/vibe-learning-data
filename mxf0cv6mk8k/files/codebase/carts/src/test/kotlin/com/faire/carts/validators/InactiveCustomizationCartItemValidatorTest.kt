package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InactiveCustomizationCartItemValidatorTest {
    private val validator = InactiveCustomizationCartItemValidator(mockk<CartItemIssueBuilder>())

    @Test
    fun `does not match when all answered customizations are active`() {
        val customizationToken1 = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationToken2 = Token.generate<PRODUCT_CUSTOMIZATION>()
        val appliedCustomization1 = buildCartProductCustomization(customizationToken1, active = true)
        val appliedCustomization2 = buildCartProductCustomization(customizationToken2, active = true)
        val itemCustomization1 = ItemCustomization(productCustomizationToken = customizationToken1.id)
        val itemCustomization2 = ItemCustomization(productCustomizationToken = customizationToken2.id)

        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(itemCustomization1, itemCustomization2),
                    appliedCustomizations = listOf(appliedCustomization1, appliedCustomization2),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `matches when one of two answered customizations is missing from active applied customizations`() {
        val customizationToken1 = Token.generate<PRODUCT_CUSTOMIZATION>()
        val customizationToken2 = Token.generate<PRODUCT_CUSTOMIZATION>()
        val appliedCustomization1 = buildCartProductCustomization(customizationToken1, active = true)
        val itemCustomization1 = ItemCustomization(productCustomizationToken = customizationToken1.id)
        val itemCustomization2 = ItemCustomization(productCustomizationToken = customizationToken2.id)

        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(itemCustomization1, itemCustomization2),
                    appliedCustomizations = listOf(appliedCustomization1),
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `matches when an answered customization is present but inactive`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val appliedCustomization = buildCartProductCustomization(customizationToken, active = false)
        val itemCustomization = ItemCustomization(productCustomizationToken = customizationToken.id)

        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(itemCustomization),
                    appliedCustomizations = listOf(appliedCustomization),
                ),
                retailer = null,
            ),
        ).isTrue()
    }

    @Test
    fun `does not match when item has no answered customizations`() {
        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(),
                    appliedCustomizations = listOf(),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `ignores customization answers with null productCustomizationToken`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val appliedCustomization = buildCartProductCustomization(customizationToken, active = true)
        val itemCustomizationWithToken = ItemCustomization(productCustomizationToken = customizationToken.id)
        val itemCustomizationWithoutToken = ItemCustomization(productCustomizationToken = null)

        assertThat(
            validator.match(
                CartItemForValidationFixture.create(quantity = 1, availableUnits = 1).copy(
                    customizations = listOf(itemCustomizationWithToken, itemCustomizationWithoutToken),
                    appliedCustomizations = listOf(appliedCustomization),
                ),
                retailer = null,
            ),
        ).isFalse()
    }

    private fun buildCartProductCustomization(
        token: Token<PRODUCT_CUSTOMIZATION>,
        active: Boolean,
    ): CartProductCustomization = CartProductCustomization(
        brandToken = Token.generate<BRAND>(),
        token = token,
        minOrderQuantity = 1L,
        additionalCharges = listOf(),
        active = active,
        productToken = Token.generate<PRODUCT>(),
        type = CustomizationType.TEXT,
        retailerInputMaxChars = null,
        activeAllowedValueTokens = null,
    )
}
