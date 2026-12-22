package com.faire.layout_compiler

import com.faire.common.TokenType
import com.faire.common.tokenType
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting
import com.faire.proto.data.LayoutElement
import com.faire.ranking.models.GaussianNoiseShuffling

internal object LayoutElementGaussianShuffler {
    private val CATEGORY_TILE_TYPES = setOf(
        LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL,
        LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL,
    )

    fun shuffle(
        layoutElement: LayoutElement,
        shufflingSetting: ConfigurableHomepageImprovedRelevanceShufflingSetting,
    ): LayoutElement {
        val tokenType = layoutElement.tokens.firstOrNull()?.tokenType()
        val shufflerParams = when {
            tokenType == TokenType.BRAND -> shufflingSetting.brandCarousels
            tokenType == TokenType.PRODUCT -> shufflingSetting.productCarousels
            layoutElement.type in CATEGORY_TILE_TYPES && layoutElement.tokens.isNotEmpty() ->
                shufflingSetting.categoryCarousels
            else -> return layoutElement
        }

        if (layoutElement.layoutElementData.isNotEmpty()) {
            return layoutElement.copy(
                layoutElementData = GaussianNoiseShuffling.shuffle(
                    items = layoutElement.layoutElementData,
                    decayRate = shufflerParams?.decayRate,
                    standardDeviation = shufflerParams?.standardDeviation,
                ),
            )
        }

        return layoutElement.copy(
            tokens = GaussianNoiseShuffling.shuffle(
                items = layoutElement.tokens,
                decayRate = shufflerParams?.decayRate,
                standardDeviation = shufflerParams?.standardDeviation,
            ),
        )
    }
}
