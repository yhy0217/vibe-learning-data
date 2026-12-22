package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

private const val MAX_DELETED_FAIRE_PRODUCTS_TO_SKIP = 5

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object FaireProductIdempotenceTokenResolver {
    fun getIdempotenceTokenPrefix(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
        deletedFaireProductsSkipped: Int = 0,
        isSkippingOrphanedDraftFaireProductsEnabled: Boolean = false,
    ): String {
        // because products can be deleted from Faire and then recreated (e.g. a product is unlisted, deleted from
        // Faire, and then listed again), we use the number of products deleted on Faire to generate a unique idempotence
        // token for each product creation. If the product hasn't been deleted on Faire, the deleted product count won't
        // change, so the idempotence token will remain the same and the product won't be recreated.
        val deletedFaireProductCount = BrandProductOptionMatchQueries.getDeletedFaireProductCountFromOptionMatches(
            session,
            posProductId,
        )
        val orphanedDraftFaireProductCount = if (isSkippingOrphanedDraftFaireProductsEnabled) {
            BrandProductOptionMatchQueries.findOrphanedDraftFaireProductTokens(session, posProductId).size
        } else {
            0
        }
        return "${posProductId}_${deletedFaireProductCount + orphanedDraftFaireProductCount + deletedFaireProductsSkipped}"
    }

    fun <T> createSkippingDeletedFaireProducts(
        posProductId: Id<DbPosProduct>,
        isSkippingDeletedFaireProductsEnabled: Boolean,
        createWithDeletedFaireProductsSkipped: (deletedFaireProductsSkipped: Int) -> T,
        deletedFaireProductToken: (T) -> String?,
    ): T {
        val maxDeletedFaireProductsToSkip = if (isSkippingDeletedFaireProductsEnabled) MAX_DELETED_FAIRE_PRODUCTS_TO_SKIP else 0
        var deletedFaireProductsSkipped = 0
        var created = createWithDeletedFaireProductsSkipped(deletedFaireProductsSkipped)
        var deletedToken = deletedFaireProductToken(created)
        while (deletedToken != null && deletedFaireProductsSkipped < maxDeletedFaireProductsToSkip) {
            deletedFaireProductsSkipped++
            logger.info(
                "Stepping past deleted Faire product to create a new one",
                CustomLogDetails.metadata(
                    mapOf(
                        "posProductId" to posProductId,
                        "deletedFaireProductToken" to deletedToken,
                        "deletedFaireProductsSkipped" to deletedFaireProductsSkipped,
                    ),
                ),
            )
            created = createWithDeletedFaireProductsSkipped(deletedFaireProductsSkipped)
            deletedToken = deletedFaireProductToken(created)
        }
        if (deletedToken != null && isSkippingDeletedFaireProductsEnabled) {
            logger.warn(
                "Stopped stepping past deleted Faire products after reaching the cap",
                CustomLogDetails.metadata(
                    mapOf(
                        "posProductId" to posProductId,
                        "deletedFaireProductToken" to deletedToken,
                        "deletedFaireProductsSkipped" to deletedFaireProductsSkipped,
                    ),
                ),
            )
        }
        return created
    }
}
