package com.faire.catalogs.products.search.indexing.backfill

import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.search.ElasticsearchIndexingBackfill
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex.Alias
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * ElasticsearchIndexingBackfill implementation for catalog products that integrates with
 * the regular rebuild infrastructure. This allows for scheduled index rebuilds using
 * ElasticsearchIndexRebuildModule.
 */
@MovedFrom("com.faire.catalogs.products.search.indexing.CatalogsElasticsearchProductsBackfill")
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@NeverNotify
internal class CatalogsElasticsearchProductsBackfill @Inject constructor(
    private val transactor: Transactor,
    private val catalogsBrandProductSearchIndexRefresher: CatalogsBrandProductSearchIndexRefresher,
    private val clock: Clock,
) : ElasticsearchIndexingBackfill<DbCatalogProduct>() {

    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.PRODUCTS

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        // Include all products for rebuild backfill since the refresher will handle
        // filtering for searchability and deletion logic
        // The refresher will determine what should be indexed vs deleted
        return session.createYawnCriteria(DbCatalogProductTable)
    }

    override fun generateIndexables(
        keys: List<Id<DbCatalogProduct>>,
        config: BackfillConfig<Parameters>,
    ): IndexingRequests {
        val isRebuildBackfill = config.parameters.isRebuildBackfill

        // For both rebuild and normal backfills, we delegate to the existing catalog indexing
        // infrastructure which handles all the complex logic for creating IndexedProduct objects
        // and determining what should be indexed vs deleted.
        val productTokens = transactor.callReplicaReadOnly { session ->
            val products = session.createYawnCriteria(DbCatalogProductTable) { product ->
                addIn(product.id, keys)
            }.list()
            products.map { it.token }
        }

        val backfillTimeMillis = clock.currentTimeMillis()
        catalogsBrandProductSearchIndexRefresher.refreshIndexes(
            requests = productTokens.map { productToken ->
                IndexUpdateRequest.of(
                    productToken = productToken,
                    eventTimestampMillis = backfillTimeMillis,
                    IndexUpdateRequest.UpdateScope.FULL,
                )
            },
            eventTimestampMillis = backfillTimeMillis,
            jobProcessingStartTimeMillis = backfillTimeMillis,
            mode = if (isRebuildBackfill) IndexRefreshMode.SYNC else IndexRefreshMode.ASYNC,
            aliasOverrides = if (isRebuildBackfill) listOf(Alias.TEMP_INDEX_REBUILD_WRITE.name) else listOf(),
            useReplica = true,
        )

        // Return empty requests since the refresher handles the actual indexing
        // The ElasticsearchIndexingBackfill framework expects IndexingRequests but
        // the catalog indexing infrastructure is self-contained
        return IndexingRequests(
            indexingRequests = listOf(),
            recordsToDelete = listOf(),
        )
    }
}
