package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.producers.AdjustedRecommenderDataProducer.AdjustedRecommenderData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Groups product tokens by badge request scope for RecommenderData-based layouts.
 *
 * This producer extracts product tokens from [RecommenderDataWithProducts] and groups them
 * by their badge request scope, which can be overridden per recommender or use the default
 * context scope.
 */
@RunOnRequestThread
@Singleton
class RecommenderDataProductsByBadgeRenderingConfigProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        context: LayoutCompilerContext,
        @AdjustedRecommenderData adjustedRecommenderData: List<RecommenderData>,
    ): Map<LegacyRenderingConfig, List<Token<TokenType.PRODUCT>>> {
        return adjustedRecommenderData.asSequence()
            .filterIsInstance<RecommenderDataWithProducts>()
            .flatMap { data ->
                val badgeRenderingConfig = data.getRecommenderByContext(context)?.badgeRenderingConfig(context)
                    ?: context.badgeRenderingConfig
                data.effectiveProducts(context).map { product -> badgeRenderingConfig to product.token }
            }
            .groupBy({ it.first }, { it.second })
    }
}
