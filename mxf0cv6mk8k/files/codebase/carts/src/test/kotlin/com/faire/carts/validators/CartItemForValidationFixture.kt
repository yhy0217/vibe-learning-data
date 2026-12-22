package com.faire.carts.validators

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import org.joda.money.CurrencyUnit.USD

internal object CartItemForValidationFixture {
    fun create(
        quantity: Long,
        availableUnits: Long,
        allowSalesWhenOutOfStock: Boolean = false,
        productIsSalesPaused: Boolean = false,
        productOptionIsSalesPaused: Boolean = false,
        isPrePack: Boolean = false,
        answeredCustomizationContentHashes: Map<Token<com.faire.common.TokenType.PRODUCT_CUSTOMIZATION>, String> = mapOf(),
    ): CartItemForValidation {
        val cartItemToken = Token.generate<CART_ITEM>()
        return CartItemForValidation(
            token = cartItemToken,
            version = 1L,
            cartToken = Token.generate<CART>(),
            brandToken = Token.generate<BRAND>(),
            brandCartToken = Token.generate<BRAND_CART>(),
            retailerToken = null,
            brandIsActive = true,
            brandShipsFromCountry = Country.USA,
            product = ProductForValidation(
                token = Token.generate<PRODUCT>(),
                name = "product",
                isForSale = true,
                isSalesPaused = productIsSalesPaused,
                isOpenSizing = false,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                unitMultiplier = 1L,
                requiredCustomizationTokens = listOf(),
                taxonomyTypeToken = null,
                taxonomyTypeName = null,
                minOrderQuantity = 1L,
                perStyleMinOrderQuantity = 1L,
                testerPrices = listOf(),
                merchandisingType = null,
            ),
            productOption = ProductOptionForValidation(
                token = Token.generate<PRODUCT_OPTION>(),
                brandToken = Token.generate<BRAND>(),
                isForSale = true,
                isSalesPaused = productOptionIsSalesPaused,
                isPreorder = false,
                availableUnits = availableUnits,
                hasTesters = false,
                prices = listOf(),
                styleKey = null,
            ),
            productCollectionToken = null,
            isPartOfCollection = isPrePack,
            isPrePack = isPrePack,
            quantity = quantity,
            includesTester = false,
            testerPriceCents = null,
            customizations = listOf(),
            appliedCustomizations = listOf(),
            answeredCustomizationContentHashes = answeredCustomizationContentHashes,
            singleItemPrice = moneyOf(100, USD),
            savedForLater = false,
            hasPositiveQuantity = quantity > 0,
            staleEntityToken = cartItemToken,
            staleEntityVersion = 1L,
        )
    }
}
