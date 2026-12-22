package com.faire.seo

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class LayoutProductLocalizedDataFetcher @Inject internal constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
) : ProductLocalizedDataFetcher {
    override fun getLocalizedData(productToken: Token<PRODUCT>): ProductLocalizedDataFetcher.LocalizedData? {
        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            fallbackToEnglish = true,
        )[productToken] ?: return null
        return ProductLocalizedDataFetcher.LocalizedData(
            name = localizedData.name,
            description = localizedData.description,
        )
    }

    override fun getLocalizedMetadata(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey,
    ): ProductLocalizedDataFetcher.LocalizedData? {
        return getLocalizedData(productToken, localeKey, fallbackToEnglish = false)
    }

    private fun getLocalizedData(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey,
        fallbackToEnglish: Boolean,
    ): ProductLocalizedDataFetcher.LocalizedData? {
        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = localeKey,
            fallbackToEnglish = fallbackToEnglish,
        )[productToken] ?: return null
        return ProductLocalizedDataFetcher.LocalizedData(
            name = localizedData.name,
            description = localizedData.description,
        )
    }
}
