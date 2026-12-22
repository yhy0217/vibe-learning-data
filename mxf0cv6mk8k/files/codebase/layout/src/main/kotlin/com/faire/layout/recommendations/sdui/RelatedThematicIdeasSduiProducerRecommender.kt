package com.faire.layout.recommendations.sdui

import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Thematic-idea detail page "related ideas" carousel: shows the retailer's other eligible
 * thematic ideas below the one currently being viewed, dropping the viewed idea via
 * [excludedIdeas][ThematicIdeasSduiRecommendationService.getThematicIdeas].
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class RelatedThematicIdeasSduiProducerRecommender @Inject internal constructor(
    private val thematicIdeasSduiRecommendationService: ThematicIdeasSduiRecommendationService,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<RelatedThematicIdeasSduiData>() {

    override val config = RecommenderConfig(
        maxTileOverride = ThematicIdeaConstants.MAX_IMAGE_CANDIDATES_PER_CAROUSEL,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val request = context.typedRequest<ThematicIdeaPageLayoutRequest>() ?: return@produced null
            val currentIdeaToken = request.ideaToken?.toTokenOrNull<THEMATIC_IDEA>() ?: return@produced null

            val ideas = thematicIdeasSduiRecommendationService.getThematicIdeas(
                retailerToken = retailerToken,
                excludedIdeas = setOf(currentIdeaToken),
            )
            if (ideas.isEmpty()) return@produced null

            RelatedThematicIdeasSduiData(
                onClickEventName = THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL,
                ideas = ideas,
                recoveryKeys = ideas.asSequence()
                    .flatMap { it.productTokens.take(ThematicIdeaConstants.IMAGE_CANDIDATES_PER_TILE) }
                    .distinct()
                    .map { ProductForEnrichment(token = it) }
                    .toList(),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: RelatedThematicIdeasSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val isMobileApp = context.platform == LayoutElement.Platform.APP

        return thematicIdeasSduiRecommendationService.buildThematicIdeasCarousel(
            context = context,
            ideas = data.ideas,
            productKeys = context.getEffectiveRecoveryKeys(data),
            batch = batch,
            title = stringTranslator.get(CAROUSEL_TITLE_STRING_KEY),
            componentName = componentName,
            componentContainerData = null,
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = ThematicIdeaPageContainerStyleResolver.relatedIdeasVerticalSpacing(isMobileApp),
                horizontalSpacing = ThematicIdeaPageContainerStyleResolver.relatedIdeasHorizontalSpacing(isMobileApp),
                contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(isMobileApp),
            ),
        )
    }

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "layout.api.related_thematic_ideas_carousel.title"
    }
}

data class RelatedThematicIdeasSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val type: ComponentType? = null,
    override val recoveryKeys: List<ProductForEnrichment> = listOf(),
    val ideas: List<ThematicIdeaData> = listOf(),
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val showVerticalImagery: Boolean? = null
}
