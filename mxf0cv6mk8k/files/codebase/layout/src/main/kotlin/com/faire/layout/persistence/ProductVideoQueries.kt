package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection

internal object ProductVideoQueries :
    EntityWithTokenQueries<DbProductVideo, PRODUCT_VIDEO>(DbProductVideo::class.java) {
    private const val PUBLISHED_STATE = "PUBLISHED"
    private const val STAGED_STATE = "STAGED"
    private const val MAX_VIDEOS = 20

    /**
     * Mirrors the monolith `getAllPublishedForProduct` read the product detail page uses: page 1, size 20, ordered by
     * the source `updatedAt` descending.
     *
     * `source_updated_at` is second precision, so two videos touched in the same second tie. Token breaks the tie to
     * keep the read deterministic rather than letting the order vary between identical queries.
     */
    fun findPublishedForProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbProductVideo> {
        return session.createYawnCriteria(DbProductVideoTable) { productVideos ->
            addEq(productVideos.productToken, productToken)
            addEq(productVideos.isDeleted, false)
            addEq(productVideos.state, PUBLISHED_STATE)
            orderDesc(productVideos.sourceUpdatedAt)
            orderDesc(productVideos.token)
        }.maxResults(MAX_VIDEOS).list()
    }

    fun existsStagedForProductInBatch(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        importBatchId: String,
    ): Boolean {
        return session.createYawnCriteria(DbProductVideoTable) { productVideos ->
            addEq(productVideos.productToken, productToken)
            addEq(productVideos.isDeleted, false)
            addEq(productVideos.state, STAGED_STATE)
            addEq(productVideos.importBatchId, importBatchId)
        }.exists()
    }

    fun findStagedForProductInBatch(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        importBatchId: String,
    ): List<DbProductVideo> {
        return session.createYawnCriteria(DbProductVideoTable) { productVideos ->
            addEq(productVideos.productToken, productToken)
            addEq(productVideos.isDeleted, false)
            addEq(productVideos.state, STAGED_STATE)
            addEq(productVideos.importBatchId, importBatchId)
            orderDesc(productVideos.sourceUpdatedAt)
            orderDesc(productVideos.token)
        }.maxResults(MAX_VIDEOS).list()
    }

    /**
     * The published, non-deleted videos of [productTokens], latest first, as [PublishedProductVideo] rows.
     *
     * Same filter and ordering as [findPublishedForProduct] but batched and projected: callers that only need the
     * playable url skip hydrating [DbProductVideo] and its lazy thumbnail collections. Not capped per product, so
     * every candidate row is available to the caller's selection; keep the token set small.
     */
    fun findPublishedForProducts(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<PublishedProductVideo> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbProductVideoTable) { productVideos ->
            addIn(productVideos.productToken, productTokens)
            addEq(productVideos.isDeleted, false)
            addEq(productVideos.state, PUBLISHED_STATE)
            orderDesc(productVideos.sourceUpdatedAt)
            orderDesc(productVideos.token)
            project(
                ProductVideoQueries_PublishedProductVideoProjection.create(
                    productToken = productVideos.productToken,
                    videoUrl = productVideos.videoUrl,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class PublishedProductVideo(
        val productToken: Token<PRODUCT>,
        val videoUrl: String?,
    )
}
