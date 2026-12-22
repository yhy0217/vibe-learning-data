package com.faire.catalogs.web_bridge.search.sync.backfill

import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.MovedFrom
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRunTable
import com.faire.catalogs.web_bridge.service.search.sync.WebBridgeProductSearchIndexRefresher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.web_bridge.WebBridgeRun
import com.faire.search.ElasticsearchIndexingBackfill
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex.Alias
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Backfill that rebuilds the web bridge products Elasticsearch index by iterating over
 * completed web bridge runs and refreshing each brand's products.
 *
 * A brand may have multiple completed runs, so [processedBrands] tracks which brands
 * have already been refreshed to avoid redundant full-syncs across batches.
 */
@MovedFrom("com.faire.catalogs.web_bridge.search.sync.WebBridgeElasticsearchProductsBackfill")
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
@NeverNotify
internal class WebBridgeElasticsearchProductsBackfill @Inject constructor(
    private val transactor: Transactor,
    private val refresher: WebBridgeProductSearchIndexRefresher,
) : ElasticsearchIndexingBackfill<DbCatalogWebBridgeRun>() {

    private val processedBrands: MutableSet<Token<BRAND>> = ConcurrentHashMap.newKeySet()

    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.WEB_BRIDGE_PRODUCTS

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogWebBridgeRun, *> {
        return session.createYawnCriteria(DbCatalogWebBridgeRunTable) { run ->
            addEq(run.status, WebBridgeRun.Status.COMPLETED)
        }
    }

    override fun generateIndexables(
        keys: List<Id<DbCatalogWebBridgeRun>>,
        config: BackfillConfig<Parameters>,
    ): IndexingRequests {
        val aliasOverrides = if (config.parameters.isRebuildBackfill) {
            listOf(Alias.TEMP_INDEX_REBUILD_WRITE)
        } else {
            listOf()
        }

        val brandTokens = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbCatalogWebBridgeRunTable) { run ->
                addIn(run.id, keys)
            }.list().mapToSet { it.brandToken }
        }

        val newBrands = brandTokens.filter { processedBrands.add(it) }

        if (newBrands.size < brandTokens.size) {
            logger.info(
                "Skipping already-processed brands in batch",
                mapOf(
                    "totalInBatch" to brandTokens.size,
                    "newBrands" to newBrands.size,
                    "skipped" to (brandTokens.size - newBrands.size),
                ),
            )
        }

        for (brandToken in newBrands) {
            try {
                refresher.refreshAllBrandProducts(
                    brandToken = brandToken,
                    aliasOverrides = aliasOverrides,
                )
            } catch (e: Exception) {
                processedBrands.remove(brandToken)
                throw e
            }
        }

        // Return empty requests since the refresher handles indexing directly
        return IndexingRequests(
            indexingRequests = listOf(),
            recordsToDelete = listOf(),
        )
    }
}
