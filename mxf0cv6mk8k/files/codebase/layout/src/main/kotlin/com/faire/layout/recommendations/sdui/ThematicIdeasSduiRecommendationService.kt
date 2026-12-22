package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.Clock
import com.faire.events.ComponentContainerData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMultiImageTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselCandidate
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselEligibilityResolver
import com.faire.layout.thematic_ideas.LayoutThematicIdeasFetcher
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Action
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared recommendation service for thematic ideas: fetches a retailer's thematic ideas and turns
 * them into an SDUI carousel `Component`, one [SDUIMultiImageTileFactory] tile per idea (images of
 * its first 3 available [ThematicIdeaData.productTokens], its name, and a link to the idea's detail page).
 */
@Singleton
class ThematicIdeasSduiRecommendationService @Inject internal constructor(
    private val layoutThematicIdeasFetcher: LayoutThematicIdeasFetcher,
    private val tileResolver: RecommenderThematicIdeaTileResolver,
    private val slateEligibilityResolver: SlateCarouselEligibilityResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    private val clock: Clock,
) {
    /**
     * Fetches [retailerToken]'s thematic ideas, dropping any idea in [excludedIdeas] (e.g. the idea
     * currently being viewed, for a "related ideas" carousel), dropping ideas first shown more than
     * [ThematicIdeaConstants.MAX_DISPLAY_DURATION] ago, and ordering by [ThematicIdeaData.rank].
     */
    fun getThematicIdeas(
        retailerToken: Token<RETAILER>,
        excludedIdeas: Set<Token<THEMATIC_IDEA>> = setOf(),
    ): List<ThematicIdeaData> =
        layoutThematicIdeasFetcher.getThematicIdeasForRetailer(retailerToken)
            .filterNot { it.token in excludedIdeas }
            .filterNot { isExpired(it) }
            .sortedBy { it.rank }

    /**
     * Records that [ideas] were just shown, starting the clock on their expiry. Ideas that were already shown
     * before are left untouched.
     */
    fun markShown(ideas: Collection<ThematicIdeaData>) {
        layoutThematicIdeasFetcher.markShown(ideas, clock.currentInstant())
    }

    private fun isExpired(idea: ThematicIdeaData): Boolean {
        val firstShownAt = idea.firstShownAt ?: return false
        return firstShownAt.plus(ThematicIdeaConstants.MAX_DISPLAY_DURATION).isBefore(clock.currentInstant())
    }

    /**
     * Fetches a single [ideaToken] belonging to [retailerToken], e.g. for the idea's own detail page.
     */
    fun getThematicIdea(retailerToken: Token<RETAILER>, ideaToken: Token<THEMATIC_IDEA>): ThematicIdeaData? =
        layoutThematicIdeasFetcher.getThematicIdea(retailerToken, ideaToken)

    /**
     * Builds a carousel `Component` from [ideas], resolving each idea's tile out of [batch] via
     * [RecommenderThematicIdeaTileResolver]. Returns an empty list if no idea produces a tile.
     */
    fun buildThematicIdeasCarousel(
        context: LayoutCompilerContext,
        ideas: List<ThematicIdeaData>,
        productKeys: List<ProductForEnrichment>,
        batch: BatchContext,
        title: String,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
        onView: List<Action> = listOf(),
    ): List<Component> {
        if (ideas.isEmpty()) return listOf()
        val tiles = tileResolver.resolveThematicIdeaTiles(ideas, productKeys, batch)
        if (tiles.isEmpty()) return listOf()

        val carouselStyle = SDUICarouselComponentFactory.StyleSpec(
            tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Responsive(
                ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.S),
            ),
            tileWidth = TileWidth(
                fractional = FractionalTileWidth(
                    responsiveTilesPerSlide = ResponsiveFloat(
                        mobileAndAbove = 1.1f,
                        tabletAndAbove = 2.1f,
                        desktopAndAbove = 3f,
                    ),
                ),
            ),
        )
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = componentName,
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = context.requestId,
            componentContainerData = componentContainerData,
        )
        val slateConfiguration = slateEligibilityResolver.resolve(
            candidate = SlateCarouselCandidate(style = carouselStyle, title = title),
            retailerSession = { RetailerSessionData.fromSessionData(context.sessionData) },
            setting = SDUI_SLATE_CAROUSEL_261006,
        )
        val slate = slateConfiguration.slate
        if (slate != null) {
            return listOf(
                SDUICarouselComponentFactory.buildSlateComponent(
                    componentContainerStyle = componentContainerStyle,
                    header = SDUICarouselComponentFactory.SlateHeaderSpec(title = title),
                    itemsPerView = slate.sizing.itemsPerView,
                    peekNextPercent = slate.sizing.peekNextPercent,
                    tiles = tiles,
                    loggingData = loggingData,
                    onView = onView,
                    settingName = slateConfiguration.settingName,
                ),
            )
        }

        return listOf(
            SDUICarouselComponentFactory.buildComponent(
                componentContainerStyle = componentContainerStyle,
                carouselStyle = carouselStyle,
                tiles = tiles,
                includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
                text = SDUICarouselComponentFactory.TextSpec(
                    title = SDUITextFactory.createSDUIText(content = title, type = TextStyleType.PAGE_HEADER),
                ),
                loggingData = loggingData,
                onView = onView,
                settingName = slateConfiguration.settingName,
            ),
        )
    }
}
