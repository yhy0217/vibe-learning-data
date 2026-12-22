package com.faire.layout.logged_out.category_page

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import com.faire.recommendations.AnonymousUser
import com.faire.recommendations.GenericRecommender
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class GlobalBrowseRecommendedBrandsRecommender @Inject internal constructor(
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val genericBrandTokenRecommenderFactory: GenericRecommender.Factory<Token<BRAND>>,
    private val layoutElementTranslator: LayoutElementTranslator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                mainTextColor = "#333333",
                retailerIdentifier = LayoutElementIdentifier.ALL,
                type = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
                placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.GLOBAL_BROWSE_RECOMMENDED_BRANDS,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val rankedBrands = browseConfigFetcher.getRecommendation(
            audience = AnonymousUser(),
            browseIdentifier = context.secondaryIdentifier,
            componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            genericRecommenderFactory = genericBrandTokenRecommenderFactory,
        )

        if (rankedBrands.isNullOrEmpty()) return null

        val config = browseConfigFetcher.getComponentConfig(
            retailerToken = null,
            browseIdentifier = context.secondaryIdentifier,
            componentIdentifier = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
        ) ?: return null

        return layoutElement.copy(
            mainText = config.mainTextTranslationString?.let { layoutElementTranslator.get(it) } ?: "",
            tokens = rankedBrands.map { it.id },
            categoryPageIdentifier = context.secondaryIdentifier,
        )
    }
}
