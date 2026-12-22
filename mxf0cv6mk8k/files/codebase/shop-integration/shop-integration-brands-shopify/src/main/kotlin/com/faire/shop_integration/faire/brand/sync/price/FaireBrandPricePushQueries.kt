package com.faire.shop_integration.faire.brand.sync.price

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.project.YawnProjection

@YawnProjection
internal data class ProductIdAndOptionMatchId(
    val productId: Id<DbFaireBrandProduct>,
    val optionMatchId: Id<DbBrandProductOptionMatch>,
)

internal object FaireBrandPricePushQueries {
    fun getPaginatingProductIdsWithMatchedOptionsFirstPage(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        minMatchId: Id<DbBrandProductOptionMatch>,
        batchSize: Int,
    ): QueryResults {
        return getPaginatingProductIdsWithMatchedOptions(session, brandLinkId, minMatchId, batchSize)
    }

    fun getPaginatingProductIdsWithMatchedOptionsNextPage(
        session: ReadSession,
        nextPageCursor: Cursor.NextPageCursor,
    ): QueryResults {
        return getPaginatingProductIdsWithMatchedOptions(
            session = session,
            brandLinkId = nextPageCursor.brandLinkId,
            minMatchId = nextPageCursor.nextPageMinId,
            batchSize = nextPageCursor.batchSize,
        )
    }

    private fun getPaginatingProductIdsWithMatchedOptions(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        minMatchId: Id<DbBrandProductOptionMatch>,
        batchSize: Int,
    ): QueryResults {
        val productIdAndOptionMatchIds = session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { match ->
            addEq(match.brand_link, brandLinkId)
            addEq(match.match_status, MATCHED)
            val productOptions = join(match.faire_product_option)
            addNotEq(productOptions.lifecycle_state2, SOFT_DELETED)
            val products = join(productOptions.product)
            addNotEq(products.lifecycle_state2, SOFT_DELETED)
            addGt(match.id, minMatchId)
            orderAsc(match.id)
            project(
                ProductIdAndOptionMatchIdProjection.create(
                    productId = products.id,
                    optionMatchId = match.id,
                ),
            )
        }.maxResults(batchSize).list()

        return if (productIdAndOptionMatchIds.isNotEmpty()) {
            QueryResults(
                optionMatchIdsByProductId = productIdAndOptionMatchIds.groupBy({ it.productId }) { it.optionMatchId },
                cursor = Cursor.NextPageCursor(
                    brandLinkId = brandLinkId,
                    nextPageMinId = productIdAndOptionMatchIds.maxByOrNull { it.optionMatchId }!!.optionMatchId,
                    batchSize = batchSize,
                ),
            )
        } else {
            QueryResults(optionMatchIdsByProductId = mapOf(), cursor = Cursor.End)
        }
    }
}

internal data class QueryResults(
    val optionMatchIdsByProductId: Map<Id<DbFaireBrandProduct>, List<Id<DbBrandProductOptionMatch>>>,
    val cursor: Cursor,
)

internal sealed interface Cursor {
    object Start : Cursor

    data class NextPageCursor(
        val brandLinkId: Id<DbBrandLink>,
        val nextPageMinId: Id<DbBrandProductOptionMatch>,
        val batchSize: Int,
    ) : Cursor

    object End : Cursor
}
