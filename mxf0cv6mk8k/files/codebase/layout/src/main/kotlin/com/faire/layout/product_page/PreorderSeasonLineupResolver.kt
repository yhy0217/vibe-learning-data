package com.faire.layout.product_page

import com.faire.brand.brandPage
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.layout.apparel.preorders.ApparelPreorderSeasonRecommender
import com.faire.product.PreorderSeasonCalculator
import com.faire.search.filters.SearchFilterKeys
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves a brand's latest preorder season into everything the PDP evergreen-preorder surfaces
 * render: the combined-season display name, the ranked product lineup, and the "shop the season"
 * brand-page link.
 *
 * Shared by [ProductPageAtsPreorderSduiProducerRecommender] and
 * [ProductPagePreorderGridSduiProducerRecommender] so the carousel and the grid cannot promote
 * different seasons on the same brand.
 */
@Singleton
internal class PreorderSeasonLineupResolver @Inject constructor(
    private val apparelPreorderSeasonRecommender: ApparelPreorderSeasonRecommender,
    private val preorderSeasonCalculator: PreorderSeasonCalculator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    data class Lineup(
        val seasonName: String,
        val ctaLink: String,
        val productTokens: List<Token<PRODUCT>>,
    )

    fun resolve(
        brandToken: Token<BRAND>,
        numProducts: Int,
        minProducts: Int,
        excludeProductToken: Token<PRODUCT>? = null,
    ): Lineup? {
        val (seasonYearIdAndCount, productTokens) = apparelPreorderSeasonRecommender
            .getLatestPreorderSeasonAndProducts(
                brandToken = brandToken,
                numProducts = numProducts,
                minProducts = minProducts,
                excludeProductToken = excludeProductToken,
            ) ?: return null

        val (seasonYear, seasonName) = preorderSeasonCalculator.createCombinedSeasonsAlias(
            seasonYearIdAndCount.seasonYearIdentifier,
        )

        return Lineup(
            seasonName = seasonName,
            ctaLink = urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPage(
                    brandToken = brandToken,
                    seasonYear = seasonYear,
                    sorting = SearchFilterKeys.SORTING_NEWEST_KEY,
                ).toString().substringAfter(".com"),
            productTokens = productTokens,
        )
    }
}
