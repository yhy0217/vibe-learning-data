package com.faire.layout

import com.faire.proto.data.Component

/**
 * Test helpers for inspecting SDUI product-grid [Component]s in migration parity tests (with
 * [SduiComponentParity]), working for both legacy (`LayoutElement`) and modern grids. Reuses
 * [productToken] / [joinedTextContent] from the carousel extensions in this package.
 */

/** The product tokens of the grid's tiles, in render order. */
fun Component.gridProductTokens(): List<String> =
    gridComponent?.tiles.orEmpty().mapNotNull { it.productToken() }

/** Product or brand tokens of the grid's tiles, in render order (for migration parity). */
fun Component.gridTileTokens(): List<String> =
    gridComponent?.tiles.orEmpty().mapNotNull { it.productToken() ?: it.brandToken() }

/** The brand tokens of the grid's tiles, in render order. */
fun Component.gridBrandTokens(): List<String> =
    gridComponent?.tiles.orEmpty().mapNotNull { it.brandToken() }

/**
 * The grid's visible copy keyed by slot (`title`), reading the modern `gridTitle`
 * [com.faire.proto.data.SDUIText] field or falling back to the legacy `title`
 * [com.faire.proto.data.TextElement].
 */
fun Component.gridCopy(): Map<String, String?> {
    val grid = gridComponent
    return mapOf(
        "title" to (grid?.gridTitle.joinedTextContent() ?: grid?.title?.text),
    )
}
