package com.faire.carts.emulator

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

/**
 * This class is used to represent an item customization in the emulator. It is used to store the state of the item
 * customization, and to convert the item customization to a proto.
 */
class TestItemCustomization(
    val token: Token<ITEM_CUSTOMIZATION>,
    val productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
    val additionalCharge: FaireMoney,
    val type: CustomizationType,
    val value: String,
    val fileToken: Token<IMAGE>? = null,
    val allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>? = null,
) {
    fun toItemCustomization(): ItemCustomization {
        return ItemCustomization(
            token = token.id,
            productCustomizationToken = productCustomizationToken.id,
            additionalCharge = additionalCharge,
            type = type,
            value_ = value,
            fileToken = fileToken?.id,
            allowedValueToken = allowedValueToken?.id,
        )
    }
}
