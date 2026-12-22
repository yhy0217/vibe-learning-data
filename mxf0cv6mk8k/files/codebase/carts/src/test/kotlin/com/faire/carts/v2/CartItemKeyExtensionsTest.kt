package com.faire.carts.v2

import com.faire.carts.CartItemCustomizationKey
import com.faire.carts.UpdateCartClientLoggingData
import com.faire.carts.sortedCanonically
import com.faire.carts.v2.ValidatedIncrementItem.CustomizationData
import com.faire.carts.v2.ValidatedIncrementItem.IncrementIndividualItem
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemKeyExtensionsTest {

    @Test
    fun `two IMAGE answers with the same value but different fileTokens are distinct cart item keys`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()

        val itemWithFirstFile = incrementItemWithCustomization(
            productCustomizationToken = productCustomizationToken,
            fileToken = Token.generate(),
        )
        val itemWithSecondFile = incrementItemWithCustomization(
            productCustomizationToken = productCustomizationToken,
            fileToken = Token.generate(),
        )

        assertThat(itemWithFirstFile.getCartItemUniqueKey()).isNotEqualTo(itemWithSecondFile.getCartItemUniqueKey())
    }

    @Test
    fun `two LIST answers with the same value but different allowedValueTokens are distinct cart item keys`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()

        val itemWithFirstAllowedValue = incrementItemWithCustomization(
            productCustomizationToken = productCustomizationToken,
            allowedValueToken = Token.generate(),
        )
        val itemWithSecondAllowedValue = incrementItemWithCustomization(
            productCustomizationToken = productCustomizationToken,
            allowedValueToken = Token.generate(),
        )

        assertThat(itemWithFirstAllowedValue.getCartItemUniqueKey())
            .isNotEqualTo(itemWithSecondAllowedValue.getCartItemUniqueKey())
    }

    @Test
    fun `two answers with the same value, fileToken, and allowedValueToken are the same cart item key`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fileToken = Token.generate<IMAGE>()

        val first = incrementItemWithCustomization(productCustomizationToken, fileToken = fileToken)
        val second = incrementItemWithCustomization(productCustomizationToken, fileToken = fileToken)

        assertThat(first.getCartItemUniqueKey()).isEqualTo(second.getCartItemUniqueKey())
    }

    @Test
    fun `sortedCanonically orders by fileToken when the other fields tie`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fileTokenA = Token.generate<IMAGE>()
        val fileTokenB = Token.generate<IMAGE>()
        val (lowerFileToken, higherFileToken) = listOf(fileTokenA, fileTokenB).sortedBy { it.id }

        val keyWithLowerFileToken = CartItemCustomizationKey(
            customizationValue = "",
            productCustomizationToken = productCustomizationToken,
            fileToken = lowerFileToken,
        )
        val keyWithHigherFileToken = CartItemCustomizationKey(
            customizationValue = "",
            productCustomizationToken = productCustomizationToken,
            fileToken = higherFileToken,
        )

        assertThat(listOf(keyWithHigherFileToken, keyWithLowerFileToken).sortedCanonically())
            .containsExactly(keyWithLowerFileToken, keyWithHigherFileToken)
        assertThat(listOf(keyWithLowerFileToken, keyWithHigherFileToken).sortedCanonically())
            .containsExactly(keyWithLowerFileToken, keyWithHigherFileToken)
    }

    @Test
    fun `sortedCanonically orders by allowedValueToken when the other fields tie`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val allowedValueTokenA = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val allowedValueTokenB = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val (lowerAllowedValueToken, higherAllowedValueToken) =
            listOf(allowedValueTokenA, allowedValueTokenB).sortedBy { it.id }

        val keyWithLowerAllowedValueToken = CartItemCustomizationKey(
            customizationValue = "",
            productCustomizationToken = productCustomizationToken,
            allowedValueToken = lowerAllowedValueToken,
        )
        val keyWithHigherAllowedValueToken = CartItemCustomizationKey(
            customizationValue = "",
            productCustomizationToken = productCustomizationToken,
            allowedValueToken = higherAllowedValueToken,
        )

        assertThat(listOf(keyWithHigherAllowedValueToken, keyWithLowerAllowedValueToken).sortedCanonically())
            .containsExactly(keyWithLowerAllowedValueToken, keyWithHigherAllowedValueToken)
        assertThat(listOf(keyWithLowerAllowedValueToken, keyWithHigherAllowedValueToken).sortedCanonically())
            .containsExactly(keyWithLowerAllowedValueToken, keyWithHigherAllowedValueToken)
    }

    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    private fun incrementItemWithCustomization(
        productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
        fileToken: Token<IMAGE>? = null,
        allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>? = null,
    ): IncrementIndividualItem {
        return IncrementIndividualItem(
            productToken = Token.generate<PRODUCT>(),
            brandToken = Token.generate<BRAND>(),
            customizations = listOf(
                CustomizationData(
                    productCustomizationToken = productCustomizationToken,
                    value = "",
                    customizationType = null,
                    fileToken = fileToken,
                    allowedValueToken = allowedValueToken,
                ),
            ),
            quantityIncrease = 1,
            loggingData = UpdateCartClientLoggingData(),
            productOptionToken = productOptionToken,
        )
    }
}
