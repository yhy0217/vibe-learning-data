package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.yawn.query.YawnRestrictions

internal object FaireProductContentSyncQueries {
    fun getPaginatingPosProductIdsWithMatchedOptionsFirstPage(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        minId: Id<DbPosProduct>,
        batchSize: Int,
    ): QueryResults {
        return getPaginatingPosProductIdsWithMatchedOptions(session, brandLinkId, minId, batchSize)
    }

    fun getPaginatingPosProductIdsWithMatchedOptionsNextPage(
        session: ReadSession,
        nextPageCursor: Cursor.NextPageCursor,
    ): QueryResults {
        return getPaginatingPosProductIdsWithMatchedOptions(
            session = session,
            brandLinkId = nextPageCursor.brandLinkId,
            minId = nextPageCursor.nextPageMinId,
            batchSize = nextPageCursor.batchSize,
        )
    }

    private fun getPaginatingPosProductIdsWithMatchedOptions(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        minId: Id<DbPosProduct>,
        batchSize: Int,
    ): QueryResults {
        val posProductIds = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { brandProductOptionMatches ->
            val brandLinks = join(brandProductOptionMatches.brand_link)
            val posProductOptions = join(brandProductOptionMatches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(brandLinks.id, brandLinkId)
            addEq(brandProductOptionMatches.match_status, MATCHED)
            addOr(
                YawnRestrictions.eq(posProducts.status, ShopifyProduct.Status.active.name),
                YawnRestrictions.isNull(posProducts.status),
            )
            addEq(posProductOptions.deleted, false)
            addGt(posProducts.id, minId)
            orderAsc(posProducts.id)
            project(posProducts.id)
        }
            .maxResults(batchSize)
            .set()

        return if (posProductIds.isNotEmpty()) {
            QueryResults(
                posProductIds = posProductIds,
                cursor = Cursor.NextPageCursor(
                    brandLinkId = brandLinkId,
                    nextPageMinId = posProductIds.maxOrNull()!!,
                    batchSize = batchSize,
                ),
            )
        } else {
            QueryResults(posProductIds = listOf(), cursor = Cursor.End)
        }
    }
}

internal data class QueryResults(
    val posProductIds: Collection<Id<DbPosProduct>>,
    val cursor: Cursor,
)

internal sealed interface Cursor {
    object Start : Cursor

    data class NextPageCursor(
        val brandLinkId: Id<DbBrandLink>,
        val nextPageMinId: Id<DbPosProduct>,
        val batchSize: Int,
    ) : Cursor

    object End : Cursor
}
