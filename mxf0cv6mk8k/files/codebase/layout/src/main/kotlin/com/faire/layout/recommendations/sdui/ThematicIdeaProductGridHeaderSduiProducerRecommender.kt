package com.faire.layout.recommendations.sdui

import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

/**
 * Thematic-idea detail page header: a tagline ("Idea for you") above the idea's own name/description,
 * heading the product grid for the idea currently being viewed.
 */
@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class ThematicIdeaProductGridHeaderSduiProducerRecommender @Inject internal constructor(
    private val thematicIdeasSduiRecommendationService: ThematicIdeasSduiRecommendationService,
    private val stringTranslator: StringTranslator,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
) : ComponentProducerRecommender<ThematicIdeaProductGridHeaderSduiData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val request = context.request as? ThematicIdeaPageLayoutRequest ?: return@produced null
            val ideaToken = request.ideaToken?.toTokenOrNull<THEMATIC_IDEA>() ?: return@produced null

            val idea = thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken)
                ?: return@produced null
            if (idea.productTokens.isEmpty()) return@produced null

            ThematicIdeaProductGridHeaderSduiData(
                onClickEventName = THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER,
                title = idea.name,
                subtitle = idea.description,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: ThematicIdeaProductGridHeaderSduiData,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName ?: return listOf()
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val headerVerticalSpacing = ThematicIdeaPageContainerStyleResolver.headerVerticalSpacing(isMobileApp)
        val titleType = if (isMobileApp) TextStyleType.SECTION_HEADER else TextStyleType.DISPLAY_S_SERIF

        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(context.sessionData)
        val header = if (useHeaderCommunityComponent) {
            Component(
                id = generateLayoutID(),
                style = ComponentStyle(
                    responsiveTopSpacing = headerVerticalSpacing.responsiveTopSpacing,
                    responsiveBottomSpacing = headerVerticalSpacing.responsiveBottomSpacing,
                    responsiveHorizontalSpacing = HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                        isMobileApp = isMobileApp,
                        isImmersiveMobileSpacingEnabled = false,
                    ),
                    contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(isMobileApp),
                ),
                isRequiredForInteractivity = false,
                headerCommunityComponent = SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = data.title,
                        type = titleType,
                        textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                    ),
                    tagline = stringTranslator.get(TAGLINE_STRING_KEY),
                    subtitle = data.subtitle.takeIf { it.isNotBlank() },
                ),
                loggingData = ComponentLoggingData(
                    componentType = HeaderCommunityComponent::class.jvmName,
                    componentName = componentName,
                    requestId = context.requestId,
                    componentContainerDefinition = null,
                ),
            )
        } else {
            SDUIHeaderComponentFactory.buildSimpleTextHeaderComponent(
                logging = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = componentName,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                    componentContainerData = null,
                ),
                tagline = stringTranslator.get(TAGLINE_STRING_KEY),
                taglineType = TextStyleType.LABEL,
                taglineColor = ColorTokenKey.CORE_TEXT_SECONDARY,
                title = data.title,
                titleType = titleType,
                subtitle = data.subtitle,
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = headerVerticalSpacing,
                    horizontalSpacing = ThematicIdeaPageContainerStyleResolver.horizontalSpacing(isMobileApp),
                    contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(isMobileApp),
                ),
            )
        }

        return listOfNotNull(header)
    }

    companion object {
        const val TAGLINE_STRING_KEY = "layout.api.thematic_idea_product_grid_header.tagline"
    }
}

data class ThematicIdeaProductGridHeaderSduiData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    val title: String,
    val subtitle: String,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = null
}
