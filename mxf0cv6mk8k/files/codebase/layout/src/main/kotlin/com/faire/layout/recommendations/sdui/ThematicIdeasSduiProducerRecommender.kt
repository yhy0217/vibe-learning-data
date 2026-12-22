package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.THEMATIC_IDEAS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout.thematic_ideas.ThematicIdeasRetailerEligibilityResolver
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Homepage thematic-ideas carousel. Only contributes at all if the retailer was created recently enough
 * (see [ThematicIdeasRetailerEligibilityResolver]) and has eligible thematic ideas in Dynamo (see
 * [ThematicIdeasSduiRecommendationService]); when eligible, treatment
 * retailers ([THEMATIC_IDEAS_HUB_260819]) see the real carousel and control retailers get an
 * invisible no-op component instead — both arms fire an assign-setting `onView` action so exposure
 * is recorded identically regardless of which side of the experiment they're on. Ideas are not marked
 * as shown while an employee is impersonating the retailer.
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class ThematicIdeasSduiProducerRecommender @Inject internal constructor(
    private val thematicIdeasSduiRecommendationService: ThematicIdeasSduiRecommendationService,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val retailerEligibilityResolver: ThematicIdeasRetailerEligibilityResolver,
) : ComponentProducerRecommender<ThematicIdeasSduiData>() {

    override val config = RecommenderConfig(
        maxTileOverride = ThematicIdeaConstants.MAX_IMAGE_CANDIDATES_PER_CAROUSEL,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            if (!retailerEligibilityResolver.isCreatedAtEligible(context.retailer?.createdAtMillis)) return@produced null
            val ideas = thematicIdeasSduiRecommendationService.getThematicIdeas(context.retailerToken)
            if (ideas.isEmpty()) return@produced null

            val isTreatment = settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819)
            val eligibleIdeas = if (isTreatment) ideas else listOf()
            if (isTreatment && !context.sessionData.isImpersonating) {
                thematicIdeasSduiRecommendationService.markShown(
                    ideas.take(ThematicIdeaConstants.IDEAS_MARKED_SHOWN_PER_VIEW),
                )
            }
            ThematicIdeasSduiData(
                onClickEventName = THEMATIC_IDEAS_CAROUSEL,
                type = if (isTreatment) null else ComponentType.NO_OP_LAYOUT_ELEMENT,
                ideas = eligibleIdeas,
                recoveryKeys = eligibleIdeas.asSequence()
                    .flatMap { it.productTokens.take(ThematicIdeaConstants.IMAGE_CANDIDATES_PER_TILE) }
                    .distinct()
                    .map { ProductForEnrichment(token = it) }
                    .toList(),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ThematicIdeasSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val onView = listOf(Action(assignSetting = AssignSettingAction(settingName = THEMATIC_IDEAS_HUB_260819.name)))

        if (data.type == ComponentType.NO_OP_LAYOUT_ELEMENT) {
            return listOf(buildAssignmentCarrier(context, componentName, onView))
        }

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
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = ResponsiveSpacing(
                        tabletAndAbove = if (isMobileApp) Spacing.SPACING_NONE else Spacing.XXL,
                    ),
                ),
            ),
            onView = onView,
        )
    }

    private fun buildAssignmentCarrier(
        context: LayoutCompilerContext,
        componentName: String,
        onView: List<Action>,
    ): Component {
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
                componentContainerData = null,
            ),
            onView = onView,
        )
    }

    companion object {
        const val CAROUSEL_TITLE_STRING_KEY = "layout.api.thematic_ideas_carousel.title"
    }
}

// Implements RecommenderDataWithProductTiles solely for ProductForEnrichment-keyed tile recovery; the
// carousel renders idea cards, not product tiles.
data class ThematicIdeasSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val type: ComponentType? = null,
    override val recoveryKeys: List<ProductForEnrichment> = listOf(),
    val ideas: List<ThematicIdeaData> = listOf(),
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val showVerticalImagery: Boolean? = null
}
