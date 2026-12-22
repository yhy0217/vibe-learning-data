package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.toToken
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_enrichment.FlashSaleElementDataPopulator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FlashSale
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutFlashSaleTileProducer @Inject internal constructor(
    private val flashSaleElementDataPopulator: FlashSaleElementDataPopulator,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        flashSaleTokens: List<Token<FLASH_SALE>>,
        flashSaleAndBrandPairByToken: Map<Token<FLASH_SALE>, Pair<FlashSale, LayoutBrand>>,
    ): Map<Token<FLASH_SALE>, FlashSaleTile> {
        return flashSaleElementDataPopulator.toFlashSaleLayoutElementData(
            flashSaleTokens = flashSaleTokens.map { it.id },
            isMobile = context.requestInformation.isMobileApp,
            tokenIdsToFlashSales = flashSaleAndBrandPairByToken
                .mapValues { it.value.first },
            tokenIdsToBrands = flashSaleAndBrandPairByToken.entries
                .associate { it.value.second.token!!.toToken<BRAND>() to it.value.second },
        ).associate { it.flashSaleTile!!.token!!.toToken<FLASH_SALE>() to it.flashSaleTile!! }
    }
}
