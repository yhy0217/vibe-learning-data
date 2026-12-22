package com.faire.catalogs.products.publish_readiness.service

import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Brings `product_publish_readiness` up to date for [record]'s products: a draft gets its current readiness, and any
 * other product (published or deleted) loses its row. A draft whose validation failed unexpectedly keeps its row, and
 * [record] returns it so the caller can retry.
 *
 * Validation runs before the write transaction opens, because some validators open their own. A row computed by a
 * job that started later is left alone, so a slow job can't overwrite a newer result.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class DraftPublishReadinessRecorder @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val draftPublishReadinessResolver: DraftPublishReadinessResolver,
    private val publishReadinessFactory: DbCatalogProductPublishReadiness.Factory,
) {
    fun record(productTokens: Collection<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()

        val computedAt = DateTime(clock.currentTimeMillis())
        val resolution = draftPublishReadinessResolver.resolve(productTokens)
        transactor.callPrimary { session ->
            val rowByToken = ProductPublishReadinessQueries.findByTokens(session, productTokens).associateBy { it.token }
            for (productToken in productTokens - resolution.unresolvedDraftTokens) {
                val isReadyToPublish = resolution.readinessByDraftToken[productToken]
                val row = rowByToken[productToken]
                if (row != null && row.computedAt.isAfter(computedAt)) continue
                when {
                    isReadyToPublish == null -> row?.let(session::delete)
                    row == null -> publishReadinessFactory.create(session, productToken, isReadyToPublish, computedAt)
                    else -> row.update(isReadyToPublish, computedAt)
                }
            }
        }
        return resolution.unresolvedDraftTokens
    }
}
