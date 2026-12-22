package com.faire.carts.v2

import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ValidatedIncrementItemTest {

    @Test
    fun `ItemCustomization carries fileToken and allowedValueToken into CustomizationData`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fileToken = Token.generate<IMAGE>()
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        val itemCustomization = ItemCustomization(
            productCustomizationToken = productCustomizationToken.id,
            type = CustomizationType.IMAGE,
            value_ = "",
            fileToken = fileToken.id,
            allowedValueToken = allowedValueToken.id,
        )

        val customizationData = itemCustomization.toCustomizationData()

        assertThat(customizationData.fileToken).isEqualTo(fileToken)
        assertThat(customizationData.allowedValueToken).isEqualTo(allowedValueToken)
    }

    @Test
    fun `IncrementItem CustomizationData carries fileToken and allowedValueToken into CustomizationData`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fileToken = Token.generate<IMAGE>()
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        val incrementCustomizationData = IncrementItem.CustomizationData(
            productCustomizationToken = productCustomizationToken.id,
            type = CustomizationType.LIST,
            value_ = "",
            fileToken = fileToken.id,
            allowedValueToken = allowedValueToken.id,
        )

        val customizationData = incrementCustomizationData.toCustomizationData()

        assertThat(customizationData.fileToken).isEqualTo(fileToken)
        assertThat(customizationData.allowedValueToken).isEqualTo(allowedValueToken)
    }

    @Test
    fun `CustomizationData round-trips fileToken and allowedValueToken into ItemCustomization`() {
        val productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val fileToken = Token.generate<IMAGE>()
        val allowedValueToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        val customizationData = ValidatedIncrementItem.CustomizationData(
            productCustomizationToken = productCustomizationToken,
            value = "",
            customizationType = CustomizationType.IMAGE,
            fileToken = fileToken,
            allowedValueToken = allowedValueToken,
        )

        val itemCustomization = customizationData.toItemCustomization()

        assertThat(itemCustomization.fileToken).isEqualTo(fileToken.id)
        assertThat(itemCustomization.allowedValueToken).isEqualTo(allowedValueToken.id)
    }
}
