package com.faire.layout.home_feed

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.generateLayoutID
import com.faire.layout.recommendations.sdui.ThematicIdeasSduiRecommendationService
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.thematic_ideas.ThematicIdeasRetailerEligibilityResolver
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val HEADER_COMPONENT_TYPE = "HEADER_COMPONENT"
private const val TITLE_STRING_KEY = "layout.homepage_home_feed.main_text"
private const val DISCOVER_MORE_TITLE_STRING_KEY = "layout.homepage_home_feed.main_text_discover_more"

/**
 * Emits the feed's header on the first batch only: `produces()` returns null for later batches,
 * which filters the recommender out of the request before any work happens. The title reads
 * "Discover more" instead of "Ideas for you" when the retailer has eligible thematic ideas in
 * Dynamo (see [ThematicIdeasSduiRecommendationService]), was created recently enough (see
 * [ThematicIdeasRetailerEligibilityResolver]) AND is in the [THEMATIC_IDEAS_HUB_260819]
 * treatment.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedTitleProducerRecommender @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val thematicIdeasSduiRecommendationService: ThematicIdeasSduiRecommendationService,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val thematicIdeasRetailerEligibilityResolver: ThematicIdeasRetailerEligibilityResolver,
) : ComponentProducerRecommender<HomeFeedTitleData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.request !is HomeFeedLayoutRequest) return@produced null
            if ((context.pageNumber ?: 1) > 1) return@produced null
            HomeFeedTitleData()
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: HomeFeedTitleData,
        batch: TileBatch,
    ): List<Component> {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return listOf()
        val isGridImmersionEnabled = settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val isThematicIdeasHubTreatment = settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819)
        val hasEligibleThematicIdeas = isThematicIdeasHubTreatment &&
            thematicIdeasRetailerEligibilityResolver.isCreatedAtEligible(context.retailer?.createdAtMillis) &&
            thematicIdeasSduiRecommendationService
                .getThematicIdeas(retailerSessionData.retailerToken)
                .isNotEmpty()
        val titleStringKey = if (hasEligibleThematicIdeas) DISCOVER_MORE_TITLE_STRING_KEY else TITLE_STRING_KEY

        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(context.sessionData)
        val headerComponent = if (useHeaderCommunityComponent) {
            Component(
                id = generateLayoutID(),
                style = ComponentStyle(
                    responsiveTopSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.S,
                        tabletAndAbove = Spacing.R,
                    ),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
                    horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else null,
                ),
                headerCommunityComponent = SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get(titleStringKey),
                        type = TextStyleType.PAGE_HEADER,
                        color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    ),
                ),
                loggingData = ComponentLoggingData(
                    componentType = HEADER_COMPONENT_TYPE,
                    componentName = OnClickEventNames.HOME_FEED,
                    requestId = context.requestId,
                    componentContainerDefinition = ComponentContainerDefinitionConverter
                        .getComponentContainerDefinition(OnClickEventNames.HOME_FEED),
                ),
            )
        } else {
            SDUIHeaderComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                        responsiveTopSpacing = ResponsiveSpacing(
                            mobileAndAbove = Spacing.S,
                            tabletAndAbove = Spacing.R,
                        ),
                        responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.S),
                    ),
                    horizontalSpacing = if (isGridImmersionEnabled) {
                        SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.R)
                    } else {
                        null
                    },
                ),
                titleElement = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get(titleStringKey),
                    type = TextStyleType.PAGE_HEADER,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                ),
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = OnClickEventNames.HOME_FEED,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = null,
                    requestId = context.requestId,
                    componentContainerData = ComponentContainerDefinitionConverter
                        .toComponentContainerData(OnClickEventNames.HOME_FEED),
                ),
                componentType = HEADER_COMPONENT_TYPE,
            )
        }

        return listOf(headerComponent)
    }
}

internal data class HomeFeedTitleData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.HOME_FEED_TITLE
    override val type: ComponentType? = null
}
