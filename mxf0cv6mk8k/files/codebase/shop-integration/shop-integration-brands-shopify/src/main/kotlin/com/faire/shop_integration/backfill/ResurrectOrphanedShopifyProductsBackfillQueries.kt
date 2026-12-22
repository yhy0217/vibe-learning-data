package com.faire.shop_integration.backfill

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

internal object ResurrectOrphanedShopifyProductsBackfillQueries {
    /**
     * All matches on a POS product, across every option state and match status, so the caller can tell a healthy
     * product (a MATCHED match on a live option and live Faire product) from a restructure-orphaned one (a
     * DELETED_FROM_FAIRE/DELETED match — the DELETED case has a deleted option — or a MATCHED-but-Faire-deleted ghost)
     * from a never-matched one (no matches). Deleted-option matches are intentionally included so DELETED-status
     * orphan evidence is not filtered out before detection.
     */
    fun findMatchesForPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
    ): List<DbBrandProductOptionMatch> {
        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(posProducts.id, posProductId)
        }.list()
    }
}
