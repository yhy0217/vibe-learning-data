package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.server_driven_ui_page_composers.FpsTileWrapperComponentFactory
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.Tile

private const val TILES_REQUIRED_FOR_INTERACTIVITY = 5

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal object CategoryPageGridTileWrapperFactory {
    fun gridViewSettingNames(
        searchSettingNames: Collection<String>,
        assignCondensedMobileTiles: Boolean,
        assignCatNavRedesign: Boolean,
    ): Set<String> {
        return buildSet {
            addAll(searchSettingNames)
            if (assignCondensedMobileTiles) {
                add(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name)
            }
            if (assignCatNavRedesign) {
                add(CATNAV_REDESIGN_XP_261120.name)
            }
            add(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)
        }
    }

    fun buildComponent(
        tile: Tile,
        instanceToken: String,
        tileIndex: Int,
        componentName: String,
        batchViewEventName: String,
        requestId: String,
        gridViewSettingNames: Set<String>,
        impressionPath: String,
        tileOnView: List<Action> = listOf(),
    ): Component {
        val batchViewEvent = Action(
            logEvent = LoggingAction(
                eventName = batchViewEventName,
                parameters = listOf(requestId, instanceToken),
            ),
        )
        val firstTileSettingNames = if (tileIndex == 0) gridViewSettingNames else setOf()

        return FpsTileWrapperComponentFactory.buildOne(
            spec = FpsTileWrapperComponentFactory.FpsTileWrapperSpec(
                tile = tile,
                componentName = componentName,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    componentName,
                ),
                onView = listOf(batchViewEvent) + firstTileSettingNames.toAssignSettingActions() + tileOnView,
                isRequiredForInteractivity = tileIndex < TILES_REQUIRED_FOR_INTERACTIVITY,
                impressionPath = impressionPath,
            ),
            requestId = requestId,
        )
    }
}
