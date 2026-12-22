package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.money.moneyOf
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit

@YawnProjection
internal data class ItemCustomizationData(
    val token: Token<ITEM_CUSTOMIZATION>,
    val cartItemToken: Token<CART_ITEM>?,
    val productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
    val type: CustomizationType,
    val value: String,
    val additionalChargeAmountCents: Long,
    val currency: CurrencyUnit,
    val fileToken: Token<IMAGE>?,
    val allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>?,
    val productCustomizationContentHash: String?,
) {
    fun toItemCustomization(): ItemCustomization {
        return ItemCustomization(
            token = token.id,
            productCustomizationToken = productCustomizationToken.id,
            type = type,
            value_ = value,
            additionalChargeCents = additionalChargeAmountCents,
            additionalCharge = moneyOf(additionalChargeAmountCents, currency),
            fileToken = fileToken?.id,
            allowedValueToken = allowedValueToken?.id,
        )
    }
}

internal fun List<ItemCustomizationData>.answeredContentHashes(): Map<Token<PRODUCT_CUSTOMIZATION>, String> {
    return mapNotNull { answer ->
        answer.productCustomizationContentHash?.let { answer.productCustomizationToken to it }
    }.toMap()
}
