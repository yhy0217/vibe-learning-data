package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Product names and descriptions translated into a non-English session's locale. A product or field with no
 * translation keeps the product's cached text, which is also what an English session reads.
 */
@Singleton
internal class RetailerAssistantLocalizedProductDataProducer @Inject constructor(
    private val localizedProductDataProvider: LocalizedProductDataProvider,
) : Producer {
    @Produces
    fun produces(
        localeKey: LocaleKey,
        candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>,
    ): Map<Token<PRODUCT>, LocalizedData> {
        if (localeKey.hasSameLanguageAs(LocaleKey.ENGLISH)) return mapOf()

        return localizedProductDataProvider.getLocalizedData(
            productTokens = candidatesByToken.keys.toList(),
            localeKey = localeKey,
            fallbackToEnglish = false,
        )
    }
}
