package com.faire.layout.server_driven_ui_page_composers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.generateLayoutID
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent

private const val TILE_WRAPPER_COMPONENT_TYPE = "TILE_WRAPPER_COMPONENT"

/**
 * Builds the component envelope around FPS grid tiles: one [TileWrapperComponent] per tile
 * carrying the shared logging data.
 *
 * [FpsTileWrapperSpec.isRequiredForInteractivity] defaults to false so pages can mark the
 * required components through their template's `numComponentsRequiredForInteractivity` instead
 * of per-tile logic; the explicit false keeps the field present on the wire for parity with
 * producers that always write it.
 */
@TagProductArea(ProductArea.SDUI)
object FpsTileWrapperComponentFactory {
    /**
     * Per-tile inputs the page owns: the fully built [tile], its own onView actions, the logging
     * identity, and the container style rendered around the tile.
     */
    data class FpsTileWrapperSpec(
        val tile: Tile,
        val componentName: String,
        val componentContainerDefinition: ComponentContainerDefinition?,
        val onView: List<Action> = listOf(),
        val style: Component.ComponentStyle? = null,
        val isRequiredForInteractivity: Boolean = false,
        val impressionPath: String? = null,
    )

    fun buildOne(spec: FpsTileWrapperSpec, requestId: String?): Component {
        return Component(
            id = generateLayoutID(),
            isRequiredForInteractivity = spec.isRequiredForInteractivity,
            loggingData = ComponentLoggingData(
                componentName = spec.componentName,
                requestId = requestId,
                componentType = TILE_WRAPPER_COMPONENT_TYPE,
                componentContainerDefinition = spec.componentContainerDefinition,
                impressionPath = spec.impressionPath,
            ),
            onView = spec.onView,
            style = spec.style,
            tileWrapperComponent = TileWrapperComponent(tile = spec.tile),
        )
    }
}
