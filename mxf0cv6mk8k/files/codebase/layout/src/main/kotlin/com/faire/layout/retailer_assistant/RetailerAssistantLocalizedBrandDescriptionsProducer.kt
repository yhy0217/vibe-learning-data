package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.LocalizedBrandDataProvider
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantLocalizedBrandDescriptionsProducer @Inject constructor(
    private val localizedBrandDataProvider: LocalizedBrandDataProvider,
) : Producer {
    @Produces
    fun produces(
        localeKey: LocaleKey,
        returnedBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<BRAND>, String> {
        if (returnedBrandsByToken.isEmpty()) return mapOf()

        return localizedBrandDataProvider.getLocalizedDescriptions(returnedBrandsByToken.keys, localeKey)
    }
}
