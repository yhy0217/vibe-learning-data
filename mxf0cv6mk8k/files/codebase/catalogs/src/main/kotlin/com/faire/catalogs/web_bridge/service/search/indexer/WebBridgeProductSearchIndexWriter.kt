package com.faire.catalogs.web_bridge.service.search.indexer

import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexManager
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexer
import com.faire.search.elasticsearch.indexer.IndexingRequestMetadata
import com.faire.search.elasticsearch.indexer.IndexingUpdateRequest
import com.faire.search.elasticsearch.indexer.RefreshStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Writer class for [IndexedWebBridgeProduct] documents in Elasticsearch.
 *
 * This writer handles creating (indexing) and deleting web bridge products from the ES index.
 * Since web bridge products are synced from DynamoDB, we do full document replacements
 * rather than partial updates.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductSearchIndexWriter @Inject constructor(
    private val clock: Clock,
    private val elasticsearchMultiIndexer: ElasticsearchMultiIndexer,
    private val elasticsearchMultiIndexManager: ElasticsearchMultiIndexManager,
) {
    /**
     * Index a batch of web bridge products into Elasticsearch.
     *
     * @param indexedProducts The products to index
     * @param forceFlush Whether to force an immediate flush (synchronous indexing)
     * @param aliasOverrides Optional alias overrides for targeting specific index aliases
     */
    fun create(
        indexedProducts: List<IndexedWebBridgeProduct>,
        forceFlush: Boolean = false,
        aliasOverrides: List<AliasedElasticsearchIndex.Alias> = listOf(),
    ) {
        if (indexedProducts.isEmpty()) return

        val now = clock.currentInstant()
        elasticsearchMultiIndexer.indexBatch(
            elasticsearchIndexType = ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS,
            batch = indexedProducts.map { it.toIndexingRequest(now) },
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
            targetAliasOverride = aliasOverrides,
        )
    }

    /**
     * Delete products from the Elasticsearch index by their tokens.
     *
     * @param pageOptionTokens The page option tokens of the products to delete
     * @param forceFlush Whether to force an immediate flush
     */
    fun delete(pageOptionTokens: List<String>, forceFlush: Boolean = false) {
        if (pageOptionTokens.isEmpty()) return

        elasticsearchMultiIndexer.deleteBatch(
            elasticsearchMultiIndexer.createIndexingDeleteRequest(
                pageOptionTokens,
                indexingRequestedAt = clock.currentInstant(),
            ),
            ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS,
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
        )
    }

    /**
     * Mark products as skipped in the Elasticsearch index via partial update.
     */
    fun markAsSkipped(pageOptionTokens: List<String>, forceFlush: Boolean = false) {
        if (pageOptionTokens.isEmpty()) return

        val updates = pageOptionTokens.map { token ->
            IndexingUpdateRequest(
                token = token,
                fieldsToUpdate = mapOf(IndexedWebBridgeProduct.IS_SKIPPED to true),
                metadata = IndexingRequestMetadata.create(
                    indexingRequestedAt = clock.currentInstant(),
                ),
            )
        }
        elasticsearchMultiIndexer.updateBatch(
            elasticsearchIndexType = ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS,
            updates = updates,
            indexableClass = IndexedWebBridgeProduct::class,
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
        )
    }

    /**
     * Manually refresh the Elasticsearch index to make all indexed documents searchable.
     */
    fun refreshIndex() {
        elasticsearchMultiIndexManager.refreshIndex()
    }
}
