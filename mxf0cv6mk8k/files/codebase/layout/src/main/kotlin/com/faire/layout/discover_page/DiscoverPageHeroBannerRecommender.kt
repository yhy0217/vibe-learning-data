package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroBannerRecommender @Inject constructor(
    private val heroPolicy: DiscoverPageHeroPolicy,
    private val discoverPageHeroImageResolver: DiscoverPageHeroImageResolver,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        val defaultHero = DiscoverPageHeroContent.DEFAULT
        return listOf(
            LayoutElement(
                images = listOf(defaultHero.image),
                mainTextColor = defaultHero.mainTextColor,
                backgroundColor = defaultHero.backgroundColor,
                type = LayoutElement.Type.MARKETING_BANNER,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.DISCOVER_PAGE_HERO_BANNER,
            ),
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: LayoutElementRecommenderDataInterface,
        allRecommenderData: List<RecommenderData>,
    ): LayoutElementRecommenderDataInterface? =
        ownData.takeUnless { DiscoverPageHeroPolicy.isHiddenByGrid(allRecommenderData) }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val query = context.typedRequest<DiscoverPageLayoutRequest>()!!.query ?: return null
        if (heroPolicy.usesNativeHero(context)) return null
        val hero = discoverPageHeroImageResolver.resolveCustomContent(
            query = query,
            localeKey = context.localeKey,
            sessionData = context.sessionData,
        ) ?: return layoutElement

        return layoutElement.copy(
            images = listOf(hero.image),
            mainTextColor = hero.mainTextColor,
            backgroundColor = hero.backgroundColor,
        )
    }
}
