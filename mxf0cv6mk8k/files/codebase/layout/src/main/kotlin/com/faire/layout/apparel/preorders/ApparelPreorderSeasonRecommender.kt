package com.faire.layout.apparel.preorders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.layout.persistence.PreorderDateCount
import org.joda.time.DateTime

interface ApparelPreorderSeasonRecommender {
    companion object {
        const val PREORDER_LOOKBACK_WEEKS = 6
    }

    fun getLatestPreorderSeasonAndProducts(
        brandToken: Token<BRAND>,
        numProducts: Int,
        minProducts: Int,
        excludeProductToken: Token<PRODUCT>? = null,
    ): Pair<SeasonYearIdentifierAndProductCount, List<Token<PRODUCT>>>?

    fun fetchPreordersProductsForBrandBySeason(
        brandToken: Token<BRAND>,
        start: DateTime,
        end: DateTime,
        maxResults: Int,
        excludeProductToken: Token<PRODUCT>? = null,
    ): List<Token<PRODUCT>>

    interface DataLoader {
        fun getPreorderDateCountsForBrand(
            brandToken: Token<BRAND>,
            apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        ): List<PreorderDateCount>

        fun getProductsForBrandBySeason(
            brandToken: Token<BRAND>,
            start: DateTime,
            end: DateTime,
            maxResults: Int,
            apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
            excludeProductToken: Token<PRODUCT>? = null,
        ): List<Token<PRODUCT>>
    }
}
