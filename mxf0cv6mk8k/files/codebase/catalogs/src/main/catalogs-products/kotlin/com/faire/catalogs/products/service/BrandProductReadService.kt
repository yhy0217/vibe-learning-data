@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.service

import com.faire.brand.BrandOverrideLocaleKeyProvider
import com.faire.catalogs.brand.api.ProductApiAuthorizationHelper
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.product.EnhancedProductFetcher
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Brand-portal read specialization for products: resolves caller auth and locale, then delegates the
 * fetch to [ProductReadService].
 */
@Singleton
internal class BrandProductReadService @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productReadService: ProductReadService,
    private val brandOverrideLocaleKeyProvider: BrandOverrideLocaleKeyProvider,
    private val authorizationHelper: ProductApiAuthorizationHelper,
) {

    fun getBrandProduct(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean,
        overrideLanguage: Language? = null,
        includeTranslationOverrides: Boolean = false,
    ): EnhancedProductFetcher.EnhancedProductData {
        val overrideLocaleKey = authorizeAndResolveOverrideLocaleKey(productToken, overrideLanguage)
        return productReadService.fetch(
            productToken = productToken,
            includeInactivePrepacks = includeInactivePrepacks,
            overrideLocaleKey = overrideLocaleKey,
            includeTranslationOverrides = includeTranslationOverrides,
        )
    }

    fun getBrandProductForEditor(
        productToken: Token<PRODUCT>,
        includeInactivePrepacks: Boolean,
        overrideLanguage: Language? = null,
        includeTranslationOverrides: Boolean = false,
    ): ProductReadService.BrandProductForEditorData {
        val overrideLocaleKey = authorizeAndResolveOverrideLocaleKey(productToken, overrideLanguage)
        return productReadService.fetchForEditor(
            productToken = productToken,
            includeInactivePrepacks = includeInactivePrepacks,
            overrideLocaleKey = overrideLocaleKey,
            includeTranslationOverrides = includeTranslationOverrides,
        )
    }

    private fun authorizeAndResolveOverrideLocaleKey(
        productToken: Token<PRODUCT>,
        overrideLanguage: Language?,
    ): LocaleKey? {
        val sessionData = sessionDataProvider.getOrThrow()
        authorizationHelper.checkCallerAccessToProduct(productToken, sessionData)
        return brandOverrideLocaleKeyProvider.getOverrideLocaleKey(
            brandToken = sessionData.brandToken,
            overrideLanguage = overrideLanguage,
        )
    }
}
