package com.faire.catalogs.products.search.indexer.writer.service

import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexManager
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexer
import com.faire.search.elasticsearch.indexer.IndexableUpdate
import com.faire.search.elasticsearch.indexer.RefreshStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The [IndexedProduct] writer class using ElasticSearch.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexElasticsearchWriter @Inject constructor(
    private val clock: Clock,
    private val elasticsearchMultiIndexer: ElasticsearchMultiIndexer,
    private val elasticsearchMultiIndexManager: ElasticsearchMultiIndexManager,
) {
    fun create(
        indexedProducts: List<IndexedProduct>,
        forceFlush: Boolean = false,
        aliasOverrides: List<AliasedElasticsearchIndex.Alias> = listOf(),
    ) {
        val now = clock.currentInstant()
        elasticsearchMultiIndexer.indexBatch(
            elasticsearchIndexType = ElasticsearchIndexType.PRODUCTS,
            batch = indexedProducts.map { it.toIndexingRequest(now) },
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
            targetAliasOverride = aliasOverrides,
        )
    }

    fun update(indexableUpdateProducts: Collection<IndexableUpdateProduct>, forceFlush: Boolean = false) {
        val fieldsToUpdateByProduct = mutableMapOf<String, MutableMap<String, Any?>>()
        for (indexableUpdateProduct in indexableUpdateProducts) {
            val fieldsToUpdate = fieldsToUpdateByProduct.getOrPut(indexableUpdateProduct.token) { mutableMapOf() }
            val partialFieldsToUpdate = indexableUpdateProduct.getFieldsToUpdate()
            for (key in partialFieldsToUpdate.keys) {
                check(!fieldsToUpdate.containsKey(key)) { "Repeated key found in partial updates: {$key}" }
            }
            fieldsToUpdate.putAll(partialFieldsToUpdate)
        }

        val indexableUpdates = elasticsearchMultiIndexer.createIndexingUpdateRequest(
            fieldsToUpdateByProduct.map { (productToken, fieldsToUpdate) ->
                IndexableUpdate(productToken, fieldsToUpdate)
            },
            indexingRequestedAt = clock.currentInstant(),
        )

        elasticsearchMultiIndexer.updateBatch(
            elasticsearchIndexType = ElasticsearchIndexType.PRODUCTS,
            updates = indexableUpdates,
            indexableClass = IndexedProduct::class,
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
        )
    }

    fun delete(productTokens: List<Token<PRODUCT>>, forceFlush: Boolean = false) {
        elasticsearchMultiIndexer.deleteBatch(
            elasticsearchMultiIndexer.createIndexingDeleteRequest(
                productTokens.map { it.id },
                indexingRequestedAt = clock.currentInstant(),
            ),
            ElasticsearchIndexType.PRODUCTS,
            refreshStrategy = if (forceFlush) RefreshStrategy.ForceFlush() else RefreshStrategy.BufferAndAsyncRefresh,
        )
    }

    fun refreshIndex() {
        elasticsearchMultiIndexManager.refreshIndex()
    }
}
