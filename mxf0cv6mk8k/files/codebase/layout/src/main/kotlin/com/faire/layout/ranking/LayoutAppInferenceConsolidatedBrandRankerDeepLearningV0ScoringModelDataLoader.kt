package com.faire.layout.ranking

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.ranking.LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel.DataLoader.ConsolidatedBrandRankerBrands
import jakarta.inject.Inject

class LayoutAppInferenceConsolidatedBrandRankerDeepLearningV0ScoringModelDataLoader @Inject internal constructor(
    private val wireCache: WireCache,
) : LayoutInferenceConsolidatedBrandRankerDeepLearningV0ScoringModel.DataLoader {
    override fun getConsolidatedBrandRankerBrands(
        tokens: Set<Token<TokenType.BRAND>>,
    ): Map<Token<TokenType.BRAND>, ConsolidatedBrandRankerBrands> {
        return wireCache
            .getBrandsByTokens(tokens)
            .mapValues { entry ->
                ConsolidatedBrandRankerBrands(
                    token = entry.key,
                    basedInCountry = entry.value.basedInCountry,
                    basedInState = entry.value.basedInState,
                    name = entry.value.name!!,
                    firstActiveAt = entry.value.firstActiveAt,
                    firstOrderMinimumAmountCents = entry.value.firstOrderMinimumAmount?.amountCents,
                    primaryCategory = entry.value.primaryCategory,
                )
            }
    }
}
