package com.faire.catalogs.products.publish_readiness.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessRecorder
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnKeyedBackfill
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fills `product_publish_readiness` for existing drafts.
 *
 * By default the rows it writes don't queue search index refreshes, because a full run would queue one per draft;
 * the nightly products index rebuild indexes them instead. Set `refreshSearchIndex` to see a small run in search
 * straight away.
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@NeverNotify
@Singleton
internal class DraftPublishReadinessBackfill @Inject constructor(
    private val draftPublishReadinessRecorder: DraftPublishReadinessRecorder,
    private val searchIndexSyncContext: SearchIndexSyncContext,
) : YawnKeyedBackfill<DbCatalogProduct, Token<PRODUCT>, DraftPublishReadinessBackfill.Parameters>() {

    override fun primaryKeyName(): String = "token"

    override fun primaryKeyHibernateName(): String = "token"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.states.lifecycleState, DRAFT)

            val brandTokens = config.parameters.parseBrandTokens()
            if (brandTokens.isNotEmpty()) {
                addIn(product.brandToken, brandTokens)
            }
        }
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<Parameters>) {
        if (config.dryRun) return

        if (config.parameters.refreshSearchIndex) {
            draftPublishReadinessRecorder.record(keys)
        } else {
            searchIndexSyncContext.withDeferredScopes(setOf(UpdateScope.PUBLISH_READINESS)) {
                draftPublishReadinessRecorder.record(keys)
            }
        }
    }

    data class Parameters(
        @Description("brand tokens separated by comma, leave blank for all")
        val brandTokens: String?,
        @Description("Queue a search index refresh for each row written; leave off for a full run")
        val refreshSearchIndex: Boolean = false,
    ) {
        fun parseBrandTokens(): List<Token<BRAND>> {
            return brandTokens?.split(",")?.map { it.trim().toToken() } ?: listOf()
        }
    }
}
