package com.faire.layout.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroSduiRecommender @Inject constructor(
    private val heroPolicy: DiscoverPageHeroPolicy,
    private val imageResolver: DiscoverPageHeroImageResolver,
) : ComponentProducerRecommender<DiscoverPageHeroSduiData>() {
    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? = produced(context) {
        val query = context.typedRequest<DiscoverPageLayoutRequest>()?.query ?: return@produced null
        if (!heroPolicy.usesNativeHero(context)) return@produced null

        val content = imageResolver.resolveCustomContent(query, context.localeKey, context.sessionData)
            ?: DiscoverPageHeroContent.DEFAULT
        DiscoverPageHeroSduiData(content = content)
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: DiscoverPageHeroSduiData,
        allRecommenderData: List<RecommenderData>,
    ): DiscoverPageHeroSduiData? =
        ownData.takeUnless { DiscoverPageHeroPolicy.isHiddenByGrid(allRecommenderData) }

    override fun convert(
        context: LayoutCompilerContext,
        data: DiscoverPageHeroSduiData,
        batch: TileBatch,
    ): List<Component> = listOf(SDUIDiscoverHeroComponentFactory.buildComponent(data.content, context.requestId))
}

internal data class DiscoverPageHeroSduiData(
    val content: DiscoverPageHeroContent,
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName = OnClickEventNames.DISCOVER_PAGE_HERO_BANNER
    override val type = ComponentType.MARKETING_BANNER
    override val placement = LayoutElement.Placement.ABOVE_TITLE
}
