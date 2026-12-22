package com.faire.layout_compiler.product_tiles.producers

import com.faire.images.isSameImageAs
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.toProto

/**
 * Finds the option whose image is a tile's hero, by image token or URL. Swatch options are checked first so that, as
 * on the legacy tile, a swatched colour wins over other options that share its image.
 */
internal object ProductHeroOptionMatcher {
    fun matchingOptionToken(tile: ProductTileData, hero: ProductTileData.Image?): String? {
        val heroProto = hero?.toProto() ?: return null
        return (tile.swatchOptionImages + tile.optionImages)
            .firstOrNull { heroProto.isSameImageAs(it.image?.toProto()) }
            ?.optionToken
    }
}
