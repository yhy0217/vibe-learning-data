package com.faire.layout.browse_landing_page.retailer_layout_recommenders

import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationLinkConstants.FAIRE_SOURCE_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils
import com.faire.layout.browse_landing_page.BrowseTabTopGridBrandUpdatesBadgeResolver
import com.faire.layout.browse_landing_page.BrowseTabTopGridInsightImageResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ServerColor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_COLLAPSED_ROWS = 3
private const val BACKGROUND_HEX_COLOR = "#FDEBD0"

/**
 * Builds the expandable top grid for the revamped mobile Browse tab.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabTopGridProducerRecommender @Inject internal constructor(
    private val browseTabTopGridInsightImageResolver: BrowseTabTopGridInsightImageResolver,
    private val browseTabTopGridBrandUpdatesBadgeResolver: BrowseTabTopGridBrandUpdatesBadgeResolver,
    private val browseTabTileGridUtils: BrowseTabTileGridUtils,
) : ComponentProducerRecommender<BrowseTabTopGridUpdatedData>() {

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        topGridEntries: Result<BrowseTabTopGridEntries?>,
        @BrowseTabTopGridBrandUpdatesImage brandUpdatesImage: Result<Image?>,
        @BrowseTabTopGridBrandUpdatesBadge brandUpdatesBadge: Result<String?>,
        @BrowseTabTopGridFaireSourceImage faireSourceImage: Result<Image?>,
    ): RecommenderData? {
        return produced(context) {
            val topGrid = topGridEntries.getOrThrow() ?: return@produced null

            val tiles = if (topGrid.areInsightsProducedInGraph) {
                topGrid.tiles.map { tile ->
                    when (tile.identifier) {
                        BRAND_UPDATES_IDENTIFIER -> tile.copy(
                            image = brandUpdatesImage.getOrThrow() ?: tile.image,
                            overlayText = brandUpdatesBadge.getOrThrow(),
                        )
                        FAIRE_SOURCE_IDENTIFIER -> tile.copy(image = faireSourceImage.getOrThrow() ?: tile.image)
                        else -> tile
                    }
                }
            } else {
                topGrid.tiles.map { tile ->
                    when (tile.identifier) {
                        BRAND_UPDATES_IDENTIFIER -> tile.withBrandInsightsOverrides(topGrid.retailerToken)
                        FAIRE_SOURCE_IDENTIFIER -> tile.withFaireSourceImageOverride(topGrid.retailerToken)
                        else -> tile
                    }
                }
            }

            if (tiles.isEmpty()) return@produced null

            BrowseTabTopGridUpdatedData(
                tiles = tiles,
                onClickEventName = OnClickEventNames.BROWSE_TAB_TOP_GRID,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseTabTopGridUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val tiles = data.tiles.mapIndexed { position, tile ->
            browseTabTileGridUtils.buildNavigationTile(
                instanceIdentifier = tile.identifier,
                tilePosition = position,
                firstImageUrl = tile.image.url,
                displayText = tile.displayText,
                onClick = listOf(Action(navigate = NavigateAction(link = tile.url))),
                notificationBadgeText = tile.overlayText,
                onView = tile.settingsToAssignOnView.map {
                    Action(assignSetting = AssignSettingAction(settingName = it))
                },
                backgroundColor = ServerColor(colorHexValue = BACKGROUND_HEX_COLOR),
            )
        }
        return listOf(
            browseTabTileGridUtils.buildBrowseTabGrid(
                tiles = tiles,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = getRecommenderClassName(),
                    componentInstanceIdentifier = data.identifier,
                    requiredForPageLoadAnalytics = true,
                    requestId = context.requestId,
                ),
                fixedExpand = SDUIGridComponentFactory.ExpandTruncationSpec(
                    collapsedMaxRows = MAX_COLLAPSED_ROWS,
                    variant = ButtonElement.ButtonVariant.SECONDARY,
                    onClick = listOf(
                        Action(
                            logEvent = LoggingAction(
                                eventName = "categories-browse_tab_expand_top_grid_click-action_category_click",
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun BrowseTabTopGridTileData.withFaireSourceImageOverride(
        retailerToken: Token<RETAILER>,
    ): BrowseTabTopGridTileData {
        val overrideImage = browseTabTopGridInsightImageResolver.faireSourceImage(retailerToken)
            ?: return this
        return copy(image = overrideImage)
    }

    private fun BrowseTabTopGridTileData.withBrandInsightsOverrides(
        retailerToken: Token<RETAILER>,
    ): BrowseTabTopGridTileData {
        return copy(
            image = browseTabTopGridInsightImageResolver.brandUpdatesImage(retailerToken) ?: image,
            overlayText = browseTabTopGridBrandUpdatesBadgeResolver.badgeText(retailerToken),
        )
    }
}

data class BrowseTabTopGridUpdatedData(
    override val recommenderClassName: String? = null,
    val tiles: List<BrowseTabTopGridTileData>,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
) : RecommenderData

data class BrowseTabTopGridTileData(
    val identifier: String,
    val displayText: String,
    val image: Image,
    val url: String,
    /** Formatted overlay copy for the Brand Updates tile ("New" / "10+"). */
    val overlayText: String? = null,
    val settingsToAssignOnView: List<String> = listOf(),
)
