package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.images.ImageUpdater
import com.faire.persistence.WriteSession
import jakarta.inject.Inject

/**
 * Moves an image-ordering tag onto the suggested image, clearing it from the product's other images so no two images
 * claim the same slot, or removes tags from all of a product's images. Writes go through [ImageUpdater] so the change
 * is synced back to the monolith.
 */
internal class ImageOrderingTagWriter @Inject constructor(
    private val imageUpdater: ImageUpdater,
) {
    fun moveTag(
        session: WriteSession,
        product: DbCatalogProduct,
        imageToken: Token<IMAGE>,
        tag: String,
    ) {
        product.images
            .filter { it.token != imageToken && it.tags.contains(tag) }
            .forEach { imageUpdater.removeTag(session, it, tag) }

        val image = ImageQueries.findByToken(session, imageToken)
        if (!image.tags.contains(tag)) {
            imageUpdater.addTag(session, image, tag)
        }
    }

    fun removeTags(
        session: WriteSession,
        product: DbCatalogProduct,
        tags: Set<String>,
    ) {
        product.images
            .filter { image -> image.tags.any { it in tags } }
            .forEach { imageUpdater.setTags(session, it, it.tags - tags) }
    }
}
