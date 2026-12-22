@file:TagProductArea(ProductArea.PRODUCTS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableStringIdentifier
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCustomizationTypeEnum

private val PRODUCT_CUSTOMIZATION by eventIdentifier<
    Token<TokenType.PRODUCT_CUSTOMIZATION>,
    ProductCustomizationEvent,
    >()

fun ServiceEventFixture.createProductCustomization(
    token: Token<TokenType.PRODUCT_CUSTOMIZATION> = tokenGenerator.generateToken(TokenType.PRODUCT_CUSTOMIZATION),
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    type: ProductCustomizationTypeEnum.CustomizationType,
    required: Boolean,
    minOrderQuantity: InventoryQuantity.Quantity,
    instructions: String,
    retailerInputMaxChars: Long,
    active: Boolean,
    localizedData: List<ProductCustomizationEvent.LocalizedData>,
    additionalChargeAmount: List<ProductCustomizationEvent.AdditionalChargeAmount>,
    instructionsLocalizableStringId: LocalizableStringIdentifier? = null,
    fieldName: String? = null,
    fieldNameLocalizableStringId: LocalizableStringIdentifier? = null,
    acceptedFileTypes: List<String>? = null,
    allowedValues: List<ProductCustomizationEvent.AllowedValue>? = null,
    orderIndex: Int? = null,
): ProductCustomizationEvent {
    return createEvent(PRODUCT_CUSTOMIZATION, token) {
        ProductCustomizationEvent(
            token = token,
            version = 0,
            productToken = productToken,
            brandToken = brandToken,
            type = type,
            required = required,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            instructionsLocalizableStringId = instructionsLocalizableStringId,
            fieldName = fieldName,
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
            acceptedFileTypes = acceptedFileTypes,
            retailerInputMaxChars = retailerInputMaxChars,
            active = active,
            localizedData = localizedData,
            allowedValues = allowedValues,
            additionalChargeAmount = additionalChargeAmount,
            orderIndex = orderIndex,
        )
    }
}

fun ServiceEventFixture.updateProductCustomization(
    token: Token<TokenType.PRODUCT_CUSTOMIZATION>,
    eventModifier: (event: ProductCustomizationEvent) -> ProductCustomizationEvent,
): ProductCustomizationEvent = updateEvent(PRODUCT_CUSTOMIZATION, token, eventModifier)

fun ServiceEventFixture.getProductCustomizationsByProduct(
    productToken: Token<PRODUCT>,
): List<ProductCustomizationEvent> =
    getEvents(PRODUCT_CUSTOMIZATION)
        .filter { it.productToken == productToken }
