package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.localization.LocaleKey

internal interface CartProductLoader {
    fun loadCartProductsForRetrieval(
        productTokens: Collection<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, CartProductForCartRetrieval>

    fun loadCartProductsForUpdate(
        productTokens: Collection<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, CartProductForCartUpdate>

    fun loadCartProductOptionsForRetrieval(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>

    fun loadCartProductOptionsForUpdate(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>

    fun loadCartPrePacksByProductTokens(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PREPACK>, CartProductCollection>

    fun loadCartPrePacksByProductCollectionTokens(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, CartProductCollection>

    fun loadCartProductCollections(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, CartProductCollection>

    fun loadProductCustomizations(
        productCustomizationTokens: Collection<Token<PRODUCT_CUSTOMIZATION>>,
    ): Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization>

    fun loadActiveRequiredProductCustomizationsTokensByProductToken(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<Token<PRODUCT_CUSTOMIZATION>>>
}
