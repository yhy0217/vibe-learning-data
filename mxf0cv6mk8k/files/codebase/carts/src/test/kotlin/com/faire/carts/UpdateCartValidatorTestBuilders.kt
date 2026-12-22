package com.faire.carts

import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

internal fun buildCartProduct(
    lifecycleState: LifecycleState?,
    customizations: List<CartProductCustomization> = listOf(),
): CartProductForCartUpdate = CartProductForCartUpdate(
    token = Token.generate(),
    brandToken = Token.generate(),
    name = "test product",
    isOpenSizing = false,
    perStyleMinOrderQuantity = 0,
    customizations = customizations,
    preorderable = false,
    expectedShipWindow = null,
    custom = false,
    isDeleted = false,
    lifecycleState = lifecycleState,
    testerPrices = listOf(),
    merchandisingType = null,
)

internal fun buildUpdateRequestCartItem(
    productOptionToken: Token<PRODUCT_OPTION>,
    customizations: List<ItemCustomization>,
    productToken: Token<PRODUCT>? = Token.generate(),
): UpdateRequestCartItem = UpdateRequestCartItem(
    productToken = productToken,
    productOptionToken = productOptionToken,
    quantity = 1L,
    customizations = customizations,
)

internal fun buildCartProductCustomization(
    productToken: Token<PRODUCT>,
    type: CustomizationType?,
    required: Boolean = false,
    retailerInputMaxChars: Long? = null,
    activeAllowedValueTokens: Set<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>? = null,
    active: Boolean = true,
): CartProductCustomization = CartProductCustomization(
    brandToken = Token.generate<BRAND>(),
    token = Token.generate<PRODUCT_CUSTOMIZATION>(),
    minOrderQuantity = 1L,
    additionalCharges = listOf(),
    active = active,
    productToken = productToken,
    required = required,
    type = type,
    retailerInputMaxChars = retailerInputMaxChars,
    activeAllowedValueTokens = activeAllowedValueTokens,
)

internal fun buildCartProductOption(
    productToken: Token<PRODUCT>,
    lifecycleState: LifecycleState?,
): CartProductOptionForCartUpdate = CartProductOptionForCartUpdate(
    token = Token.generate(),
    name = null,
    productToken = productToken,
    brandToken = Token.generate(),
    styleName = null,
    englishStyleName = null,
    orderabilityType = null,
    isPreorder = false,
    expectedShipWindow = null,
    isDeleted = false,
    lifecycleState = lifecycleState,
    hasTesters = false,
    isForSale = true,
    tariffCode = null,
    predictedTariffCode = null,
    prices = listOf(),
)
