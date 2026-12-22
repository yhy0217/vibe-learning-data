package com.faire.layout

import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.server_driven_ui_converters.utils.withoutMinimumOrderAmount
import com.faire.proto.data.Tile
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection.ProductTileTag

private fun List<ProductTileTag>?.hasColor(color: Color): Boolean {
    return this?.any { it.backgroundColor?.slateColor == color } ?: false
}

/**
 * Returns a copy of the tile with findSimilarProductsMetadata removed from the product.
 * Web uses productWithBrandInfoTile, while mobile clients use productTile.
 * Used to manually remove `findSimilarProductsMetadata` from selected surfaces.
 * findSimilarProductsMetadata is added to all DISCOVERY request scopes by default.
 */
fun Tile.withoutFindSimilarProductsMetadata(): Tile {
    return when {
        productWithBrandInfoTile != null -> {
            val product = productWithBrandInfoTile!!.product
            if (product?.findSimilarProductsMetadata != null) {
                copy(
                    productWithBrandInfoTile = productWithBrandInfoTile!!.copy(
                        product = product.copy(findSimilarProductsMetadata = null),
                    ),
                )
            } else {
                this
            }
        }
        productTile != null -> {
            val product = productTile!!.product
            if (product?.findSimilarProductsMetadata != null) {
                copy(
                    productTile = productTile!!.copy(
                        product = product.copy(findSimilarProductsMetadata = null),
                    ),
                )
            } else {
                this
            }
        }
        else -> this
    }
}

/**
 * Backfills findSimilarProductsMetadata.rootImpressionId to [rootImpressionId] unless already set,
 * so a Find Similar click here still traces back to the page/query that led here.
 */
fun ProductTileData.withRootImpressionId(rootImpressionId: String?): ProductTileData {
    if (rootImpressionId == null) return this
    val metadata = findSimilarProductsMetadata ?: return this
    return if (metadata.rootImpressionId == null) {
        copy(findSimilarProductsMetadata = metadata.copy(rootImpressionId = rootImpressionId))
    } else {
        this
    }
}

/**
 * Returns a copy of the tile with insiderLabel removed from the brand.
 * Web uses productWithBrandInfoTile (brand field), mobile clients use productTile (brandInfo field),
 * and the brand grid surface uses brandTile (brand field).
 * Used to hide the Insider label on selected surfaces.
 */
fun Tile.withoutInsiderLabel(): Tile {
    return when {
        productWithBrandInfoTile != null -> {
            val brand = productWithBrandInfoTile!!.brand
            val product = productWithBrandInfoTile!!.product
            if (brand?.insiderLabel != null || product?.tags.hasColor(Color.PROGRAM_SURFACE_INSIDER_PRIMARY)) {
                copy(
                    productWithBrandInfoTile = productWithBrandInfoTile!!.copy(
                        brand = brand?.copy(insiderLabel = null),
                        product = product?.withoutInsiderTags(),
                    ),
                )
            } else {
                this
            }
        }
        productTile != null -> {
            val brandInfo = productTile!!.brandInfo
            val product = productTile!!.product
            if (brandInfo?.insiderLabel != null || product?.tags.hasColor(Color.PROGRAM_SURFACE_INSIDER_PRIMARY)) {
                copy(
                    productTile = productTile!!.copy(
                        brandInfo = brandInfo?.copy(insiderLabel = null),
                        product = product?.withoutInsiderTags(),
                    ),
                )
            } else {
                this
            }
        }
        brandTile != null -> {
            val brand = brandTile!!.brand
            if (brand?.insiderLabel != null) {
                copy(
                    brandTile = brandTile!!.copy(
                        brand = brand.copy(insiderLabel = null),
                    ),
                )
            } else {
                this
            }
        }
        else -> this
    }
}

/**
 * Returns a copy of the tile with faireSourceLabel removed from the brand.
 * Web uses productWithBrandInfoTile (brand field), mobile clients use productTile (brandInfo field),
 * and the brand grid surface uses brandTile (brand field).
 * Used to hide the Faire Source label on selected surfaces.
 */
fun Tile.withoutFaireSourceLabel(): Tile {
    return when {
        productWithBrandInfoTile != null -> {
            val brand = productWithBrandInfoTile!!.brand
            val product = productWithBrandInfoTile!!.product
            if (brand?.faireSourceLabel != null || product?.tags.hasColor(Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY)) {
                copy(
                    productWithBrandInfoTile = productWithBrandInfoTile!!.copy(
                        brand = brand?.copy(faireSourceLabel = null),
                        product = product?.withoutFaireSourceTags(),
                    ),
                )
            } else {
                this
            }
        }
        productTile != null -> {
            val brandInfo = productTile!!.brandInfo
            val product = productTile!!.product
            if (brandInfo?.faireSourceLabel != null || product?.tags.hasColor(Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY)) {
                copy(
                    productTile = productTile!!.copy(
                        brandInfo = brandInfo?.copy(faireSourceLabel = null),
                        product = product?.withoutFaireSourceTags(),
                    ),
                )
            } else {
                this
            }
        }
        brandTile != null -> {
            val brand = brandTile!!.brand
            if (brand?.faireSourceLabel != null) {
                copy(
                    brandTile = brandTile!!.copy(
                        brand = brand.copy(faireSourceLabel = null),
                    ),
                )
            } else {
                this
            }
        }
        else -> this
    }
}

fun Tile.withoutMinimumOrderAmount(): Tile {
    return copy(
        productWithBrandInfoTile = productWithBrandInfoTile?.let { tile ->
            tile.copy(
                brand = tile.brand?.withoutMinimumOrderAmount(),
                product = tile.product?.withoutSharedMinimumAssignment(),
            )
        },
        productTile = productTile?.let { tile ->
            tile.copy(
                brandInfo = tile.brandInfo?.withoutMinimumOrderAmount(),
                product = tile.product?.withoutSharedMinimumAssignment(),
            )
        },
        brandTile = brandTile?.let { tile ->
            tile.copy(brand = tile.brand?.withoutMinimumOrderAmount())
        },
    )
}
