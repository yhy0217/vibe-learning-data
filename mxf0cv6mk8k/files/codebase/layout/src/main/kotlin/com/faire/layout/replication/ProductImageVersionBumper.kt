package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.entity_version.child_entity.ParentEntityUpdater
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Listing quality events carry a full [Image], and replicating them writes the shared `images` row that the product
 * itself points at. Nothing in that path touches [DbProduct], so its version is not bumped and the wire cache keeps
 * serving the previous image. The `ProductEvent` that follows cannot repair this either: it compares against the
 * already-updated row, finds no relevant changes, and skips its own write.
 */
@Singleton
internal class ProductImageVersionBumper @Inject constructor(
    private val parentEntityUpdater: ParentEntityUpdater,
) {
    /**
     * Returns the product that owns [image] when replicating it would change what the product currently serves. Must
     * be called before the image is synced, while the stored image still holds the values the wire cache was built on.
     */
    fun findProductWithPendingImageChange(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        image: Image?,
    ): DbProduct? {
        val imageToken = image?.token?.toToken<IMAGE>() ?: return null
        val dbProduct = ProductsQueries.findByTokenOrNull(session, productToken) ?: return null
        val dbImage = dbProduct.images.firstOrNull { it.token == imageToken } ?: return null

        return dbProduct.takeIf { dbImage.hasRelevantChanges(image) }
    }

    fun bumpVersion(session: WriteSession, dbProduct: DbProduct) {
        parentEntityUpdater.dereferenceAndBumpParentEntityForChildUpdateAsync(session, dbProduct)
    }
}
