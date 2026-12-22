package com.faire.layout

import com.faire.proto.data.Component
import com.faire.proto.data.SDUIText
import com.faire.proto.data.Tile

/**
 * Test helpers for inspecting SDUI product-carousel [Component]s in migration parity tests (with
 * [SduiComponentParity]). They read whichever tile variant is populated, so they work for both
 * legacy (`LayoutElement`) and modern carousels.
 */

/** The product token carried by any product-tile variant on this [Tile], or null if it is not a product tile. */
fun Tile.productToken(): String? =
    productWithBrandInfoTile?.product?.product?.token
        ?: productTile?.product?.product?.token
        ?: renderableProductTile?.metadata?.productToken

/** The brand token on this [Tile], or null if it is not an SDUI brand tile. */
fun Tile.brandToken(): String? = brandTile?.brand?.token

/** The brand tokens of the carousel's tiles, in render order. */
fun Component.carouselBrandTokens(): List<String> =
    carouselComponent?.tiles.orEmpty().mapNotNull { it.brandToken() }

/** The product tokens of the carousel's tiles, in render order. */
fun Component.carouselProductTokens(): List<String> =
    carouselComponent?.tiles.orEmpty().mapNotNull { it.productToken() }

/** Product or brand tokens of the carousel's tiles, in render order (for migration parity). */
fun Component.carouselTileTokens(): List<String> =
    carouselComponent?.tiles.orEmpty().mapNotNull { it.productToken() ?: it.brandToken() }

/**
 * The carousel's visible copy keyed by slot (`title`, `tagline`, `subtitle`), read from the
 * [com.faire.proto.data.TextElement] fields that clients render on both the legacy and modern paths.
 */
fun Component.carouselCopy(): Map<String, String?> {
    val carousel = carouselComponent
    return mapOf(
        "title" to carousel?.title?.text,
        "tagline" to carousel?.tagline?.text,
        "subtitle" to carousel?.subTitle?.text,
    )
}

/** The concatenated content of an [SDUIText]'s slate segments, or null when empty/absent. */
fun SDUIText?.joinedTextContent(): String? =
    this?.slateTextSegments?.joinToString(separator = "") { it.content.orEmpty() }?.ifEmpty { null }
