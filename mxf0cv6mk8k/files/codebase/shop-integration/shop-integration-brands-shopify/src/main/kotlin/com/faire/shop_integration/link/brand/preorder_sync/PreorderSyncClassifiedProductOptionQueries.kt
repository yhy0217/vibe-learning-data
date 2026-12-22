package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.yawn.query.YawnRestrictions

internal object PreorderSyncClassifiedProductOptionQueries : EntityQueries<DbPreorderSyncClassifiedProductOption>(
    DbPreorderSyncClassifiedProductOption::class.java,
) {
    fun findByFaireProductOptionTokens(
        session: ReadSession,
        faireProductOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbPreorderSyncClassifiedProductOption> {
        if (faireProductOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) { classifiedOptions ->
            addIn(classifiedOptions.faireProductOptionToken, faireProductOptionTokens)
        }.list()
    }

    fun findDetectedPreordersByBrandLinkIdPage(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        minIdExclusive: Id<DbPreorderSyncClassifiedProductOption>,
        batchSize: Int,
    ): List<DbPreorderSyncClassifiedProductOption> {
        return session.createYawnCriteria(DbPreorderSyncClassifiedProductOptionTable) { classifiedOptions ->
            addEq(classifiedOptions.brandLinkId, brandLinkId)
            addEq(classifiedOptions.status, PreorderClassificationStatus.DETECTED_PREORDER)
            addGt(classifiedOptions.id, minIdExclusive)
            orderAsc(classifiedOptions.id)
        }
            .maxResults(batchSize)
            .list()
    }

    /**
     * Returns the subset of [faireOptionTokens] matched to an undeleted Shopify variant of an active or null-status
     * product. Keep this filter in sync with the product pages that [RefreshBrandPreorderStatusesJobHandler] fans out
     * over, so that the classified options it soft-deletes are exactly the ones no per-product refresh will visit.
     */
    fun findFaireOptionTokensWithLiveMatches(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Set<Token<PRODUCT_OPTION>> {
        if (faireOptionTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(brandProductOptionMatches.brand_link, brandLinkId)
            addIn(brandProductOptionMatches.faireProductOptionToken, faireOptionTokens)
            addEq(brandProductOptionMatches.match_status, MATCHED)
            addOr(
                YawnRestrictions.eq(posProducts.status, ShopifyProduct.Status.active.name),
                YawnRestrictions.isNull(posProducts.status),
            )
            addEq(posProductOptions.deleted, false)
            project(brandProductOptionMatches.faireProductOptionToken)
        }.set()
    }
}
