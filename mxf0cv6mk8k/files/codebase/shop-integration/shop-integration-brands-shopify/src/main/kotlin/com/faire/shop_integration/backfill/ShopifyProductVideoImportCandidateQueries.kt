package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

internal data class VideoImportCandidate(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val shopifyProductId: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
)

internal data class VideoImportCandidateBatch(
    val posProductCount: Int,
    val candidates: List<VideoImportCandidate>,
    val unmatchedCount: Int,
    val ambiguousMatchCount: Int,
    val invalidShopifyProductIdCount: Int,
    val missingLinkCredentialsCount: Int,
    val brandNotActivelyLinkedCount: Int,
)

internal object ShopifyProductVideoImportCandidateQueries {
    fun loadBatch(session: ReadSession, posProductIds: Collection<Id<DbPosProduct>>): VideoImportCandidateBatch {
        val posProducts = posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { ids ->
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addIn(posProducts.id, ids)
            }.list()
        }
        val faireProductsByPosProductId = findLiveFaireProductsByPosProductId(session, posProductIds)
        val activeBrandTokensByPosLinkId = BrandLinkQueries.findActiveBrandTokensByPosLinkIds(
            session,
            posProducts.mapToSet { it.pos_link.id },
        )

        var unmatchedCount = 0
        var ambiguousMatchCount = 0
        var invalidShopifyProductIdCount = 0
        var missingLinkCredentialsCount = 0
        var brandNotActivelyLinkedCount = 0
        val candidates = mutableListOf<VideoImportCandidate>()
        for (posProduct in posProducts) {
            val faireProducts = faireProductsByPosProductId[posProduct.id].orEmpty()
            val shopifyProductId = posProduct.external_id.toLongOrNull()
            when {
                faireProducts.isEmpty() -> unmatchedCount++
                faireProducts.size > 1 -> ambiguousMatchCount++
                shopifyProductId == null -> invalidShopifyProductIdCount++
                faireProducts.single().brandToken !in activeBrandTokensByPosLinkId[posProduct.pos_link.id].orEmpty() ->
                    brandNotActivelyLinkedCount++
                posProduct.pos_link.credentialsOrNull() == null -> missingLinkCredentialsCount++
                else -> candidates += VideoImportCandidate(
                    posLinkToken = posProduct.pos_link.token,
                    shopifyProductId = shopifyProductId,
                    productToken = faireProducts.single().productToken,
                    brandToken = faireProducts.single().brandToken,
                )
            }
        }

        return VideoImportCandidateBatch(
            posProductCount = posProducts.size,
            candidates = candidates,
            unmatchedCount = unmatchedCount,
            ambiguousMatchCount = ambiguousMatchCount,
            invalidShopifyProductIdCount = invalidShopifyProductIdCount,
            missingLinkCredentialsCount = missingLinkCredentialsCount,
            brandNotActivelyLinkedCount = brandNotActivelyLinkedCount,
        )
    }

    /**
     * Matches are per option, so one POS product has a match row for every variant. Grouping in SQL returns one row
     * per (POS product, Faire product) pair instead of one per variant, which keeps each query near the chunk size.
     */
    private fun findLiveFaireProductsByPosProductId(
        session: ReadSession,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): Map<Id<DbPosProduct>, List<LiveFaireProductMatch>> {
        return posProductIds.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { ids ->
            session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
                val posProductOptions = join(matches.pos_product_option)
                val faireProductOptions = join(matches.faire_product_option)
                val faireProducts = join(faireProductOptions.product)

                addEq(matches.match_status, MatchStatus.MATCHED)
                addEq(posProductOptions.deleted, false)
                addNotEq(faireProductOptions.lifecycle_state2, SOFT_DELETED)
                addNotEq(faireProducts.lifecycle_state2, SOFT_DELETED)
                addIn(posProductOptions.product.foreignKey, ids)
                project(
                    ShopifyProductVideoImportCandidateQueries_LiveFaireProductMatchProjection.create(
                        posProductId = YawnProjections.groupBy(posProductOptions.product.foreignKey),
                        productToken = YawnProjections.groupBy(faireProducts.token),
                        brandToken = YawnProjections.groupBy(faireProducts.brand_token),
                    ),
                )
            }.list()
        }.groupBy { it.posProductId }
    }

    @YawnProjection
    internal data class LiveFaireProductMatch(
        val posProductId: Id<DbPosProduct>,
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
    )
}
