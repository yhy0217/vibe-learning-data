package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class RetailerAssistantBrandsByTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(returnedBrands: List<LayoutBrand>): Map<Token<BRAND>, LayoutBrand> {
        return returnedBrands.associateBy { it.token!!.toToken<BRAND>() }
    }
}
