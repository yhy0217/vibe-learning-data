package com.faire.layout_compiler.rendering

import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.tiles.presentation.RenderableProductTile

/** A rendered tile and the impression logging data that its wire shape does not carry. */
internal data class RenderedProductTile(
    val tile: RenderableProductTile,
    val loggingData: ProductTileData.LoggingData,
)
