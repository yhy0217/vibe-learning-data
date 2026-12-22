package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.filterNotNullValues
import com.faire.common.toToken
import com.faire.layout.LayoutEntitiesProvider
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FlashSale
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BATCHED_FLASH_SALES_TOKENS_COUNT = 30

@Singleton
class WireFlashSalesProducer @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : Producer {
    @Produces
    fun produces(
        @Batched(BATCHED_FLASH_SALES_TOKENS_COUNT) flashSalesTokens: List<Token<FLASH_SALE>>,
    ): Map<Token<FLASH_SALE>, Pair<FlashSale, LayoutBrand>> {
        val flashSalesByToken = layoutEntitiesProvider.getFlashSalesByToken(flashSalesTokens)
        val brandsByToken = layoutEntitiesProvider.getLayoutBrandsByToken(
            brandTokens = flashSalesByToken.values.map { it.brandToken!!.toToken() },
        )

        return flashSalesByToken.mapValues { (_, flashSale) ->
            brandsByToken[flashSale.brandToken!!.toToken()]?.let { flashSale to it }
        }.filterNotNullValues()
    }
}
