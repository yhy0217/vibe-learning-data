package com.faire.layout.apparel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.time.Clock
import com.faire.layout.apparel.preorders.ApparelPreorderSeasonRecommender
import com.faire.layout.apparel.preorders.ApparelPreorderSeasonRecommender.Companion.PREORDER_LOOKBACK_WEEKS
import com.faire.layout.persistence.PreorderDateCount
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutApparelPreorderSeasonRecommenderDataLoader @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : ApparelPreorderSeasonRecommender.DataLoader {

    override fun getPreorderDateCountsForBrand(
        brandToken: Token<BRAND>,
        apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): List<PreorderDateCount> {
        return apparelTaxonomyTypeTokens.chunked(100).flatMap { taxonomyTypeTokensChunk ->
            transactor.callReplicaReadOnly { session ->
                val sinceDate = clock.currentDateTime().minusWeeks(PREORDER_LOOKBACK_WEEKS)
                ProductsQueries.getPreorderDateCountsForBrand(
                    session = session,
                    brandToken = brandToken,
                    apparelTaxonomyTypeTokens = taxonomyTypeTokensChunk.toSet(),
                    sinceDate = sinceDate,
                )
            }
        }
    }

    override fun getProductsForBrandBySeason(
        brandToken: Token<BRAND>,
        start: DateTime,
        end: DateTime,
        maxResults: Int,
        apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        excludeProductToken: Token<PRODUCT>?,
    ): List<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            ProductsQueries.getPreorderableProductsForBrandBySeason(
                session = session,
                brandToken = brandToken,
                start = start,
                end = end,
                maxResults = maxResults,
                apparelTaxonomyTypeTokens = apparelTaxonomyTypeTokens,
                excludeProductToken = excludeProductToken,
            )
        }
    }
}
