@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIVisualNavTileFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_KEY = "layout.api.stores_like_yours_hub_top_stocked_categories.title"

private const val SUBTITLE_KEY = "layout.api.stores_like_yours_hub_top_stocked_categories.subtitle"

private const val SHARE_OF_SPEND_KEY = "layout.api.stores_like_yours_hub_top_stocked_categories.share_of_spend"

private const val GRID_COLUMNS = 4

private val CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
        ResponsiveSpacing(tabletAndAbove = Spacing.XXL, desktopAndAbove = Spacing.XXL),
    ),
)

@Singleton
internal class StoresLikeYoursHubCategoryGridBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun build(context: LayoutCompilerContext, categories: List<StoresLikeYoursCategory>): List<Component> {
        return listOf(
            SDUIGridComponentFactory.buildComponent(
                componentContainerStyle = CONTAINER_STYLE,
                gridStyle = SDUIGridComponentFactory.StyleSpec(
                    columnLayout = SDUIGridComponentFactory.ColumnLayoutSpec.Fixed(GRID_COLUMNS),
                ),
                tiles = categories.mapIndexed { position, category -> buildTile(position, category) },
                text = SDUIGridComponentFactory.TextSpec(
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get(TITLE_KEY),
                        type = TextStyleType.PAGE_HEADER,
                    ),
                    subtitle = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get(SUBTITLE_KEY),
                        type = TextStyleType.PARAGRAPH,
                    ),
                ),
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_STOCKED_CATEGORIES,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = null,
                    requestId = context.requestId,
                ),
            ),
        )
    }

    private fun buildTile(position: Int, category: StoresLikeYoursCategory): Tile {
        return SDUIVisualNavTileFactory.buildTile(
            instanceIdentifier = category.pathIdentifier,
            tilePosition = position,
            firstImageUrl = category.firstImageUrl,
            secondImageUrl = category.secondImageUrl,
            title = category.name,
            subtitle = stringTranslator.get(
                SHARE_OF_SPEND_KEY,
                mapOf("percent" to category.shareOfSpendPercent.toString()),
            ),
            onClick = listOf(Action(navigate = NavigateAction(link = category.ctaLink))),
        )
    }

    companion object {
        internal const val MAX_CATEGORIES = 4
        internal const val MAX_CANDIDATE_CATEGORIES = MAX_CATEGORIES * 2
    }
}
