package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.PrepacksProducer
import com.faire.product_detail_page.producers.PrepacksProducer.PrepacksData
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantPrepacksProducer @Inject constructor(
    private val prepacksProducer: PrepacksProducer,
) : Producer {
    @Produces
    fun produces(
        localeKey: LocaleKey,
        candidatesByToken: Map<Token<PRODUCT>, LayoutProduct>,
    ): Map<Token<PRODUCT>, PrepacksData> {
        if (candidatesByToken.isEmpty()) return mapOf()

        return prepacksProducer.batchFetchPrepacks(
            productTokens = candidatesByToken.keys,
            localeKey = localeKey,
        )
    }
}
