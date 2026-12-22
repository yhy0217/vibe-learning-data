package com.faire.catalogs.web_bridge.service.search.sync

import com.faire.catalogs.persistence.replicated.DbCatalogWebBridgeImportJobItemTable
import com.faire.catalogs.persistence.replicated.entities.DbCatalogWebBridgeImportJobTable
import com.faire.catalogs.web_bridge.api.WebBridgeProductDataProvider
import com.faire.catalogs.web_bridge.api.dynamo.WebBridgeEntityResolutionDataProvider
import com.faire.catalogs.web_bridge.persistence.queries.WebBridgeSkippedProductQueries
import com.faire.catalogs.web_bridge.service.search.indexer.WebBridgeProductSearchIndexWriter
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FETCH_CHUNK_SIZE = 1000

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Refreshes the web bridge products Elasticsearch index by fetching combined product data
 * and indexing it to ES.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeProductSearchIndexRefresher @Inject constructor(
    private val productDataProvider: WebBridgeProductDataProvider,
    private val entityResolutionDataProvider: WebBridgeEntityResolutionDataProvider,
    private val indexWriter: WebBridgeProductSearchIndexWriter,
    private val clock: Clock,
    private val transactor: Transactor,
) {
    fun refreshAllBrandProducts(
        brandToken: Token<BRAND>,
        canonicalCrawlToken: String? = null,
        aliasOverrides: List<AliasedElasticsearchIndex.Alias> = listOf(),
    ) {
        // Load entity resolution first (much smaller than parser output) and filter to
        // importable tokens. canBeImported() requires isMatch == false, which can only come
        // from entity resolution data — items without ER always fail the filter.
        val importableTokens = entityResolutionDataProvider.queryByBrandToken(brandToken)
            .filterNot { it.isMatch }
            .mapToSet { it.pageOptionToken }

        if (importableTokens.isEmpty()) return

        val skippedTokens = getSkippedPageOptionTokens(brandToken)
        val importedTokens = getImportedPageOptionTokens(brandToken)

        val eligibleTokens = importableTokens - skippedTokens - importedTokens
        val skippedImportableTokens = importableTokens.intersect(skippedTokens)
        val importedImportableTokens = importableTokens.intersect(importedTokens)

        logger.info(
            "FULL_SYNC filtering: resolved importable tokens from entity resolution",
            mapOf(
                "brandToken" to brandToken.id,
                "importableCount" to importableTokens.size,
                "skippedCount" to skippedTokens.size,
                "importedCount" to importedTokens.size,
                "eligibleCount" to eligibleTokens.size,
                "skippedImportableCount" to skippedImportableTokens.size,
            ),
        )

        // Batch-fetch parser+ER data and index for eligible and skipped products.
        // Also fetch imported tokens so we can scope deletions to the requested crawl.
        val tokensToFetch = eligibleTokens + skippedImportableTokens + importedImportableTokens
        val importedToDelete = mutableListOf<String>()

        tokensToFetch.chunked(FETCH_CHUNK_SIZE).forEach { tokenChunk ->
            val products = productDataProvider.getProductsByPageOptionTokens(
                brandToken = brandToken,
                pageOptionTokens = tokenChunk,
            ).filter { product ->
                product.canBeImported() &&
                    (canonicalCrawlToken == null || product.canonicalCrawlToken == canonicalCrawlToken)
            }

            val eligible = products.filterNot { it.pageOptionToken in skippedTokens || it.pageOptionToken in importedTokens }
            if (eligible.isNotEmpty()) {
                val indexedChunk = eligible.map { productData ->
                    IndexedWebBridgeProduct.from(
                        productData = productData,
                        indexedAt = clock.currentTimeMillis(),
                    )
                }
                indexWriter.create(indexedChunk, forceFlush = true, aliasOverrides = aliasOverrides)
            }

            val skipped = products.filter { it.pageOptionToken in skippedTokens }
            if (skipped.isNotEmpty()) {
                val skippedIndexedChunk = skipped.map { productData ->
                    IndexedWebBridgeProduct.from(
                        productData = productData,
                        indexedAt = clock.currentTimeMillis(),
                        isSkipped = true,
                    )
                }
                indexWriter.create(skippedIndexedChunk, forceFlush = true, aliasOverrides = aliasOverrides)
            }

            importedToDelete += products
                .filter { it.pageOptionToken in importedTokens }
                .map { it.pageOptionToken }
        }

        // Delete imported products from ES (scoped to the requested crawl if specified)
        if (importedToDelete.isNotEmpty()) {
            indexWriter.delete(importedToDelete)
        }
    }

    fun deleteFromIndex(pageOptionTokens: List<String>) {
        indexWriter.delete(pageOptionTokens)
    }

    fun markAsSkipped(pageOptionTokens: List<String>) {
        indexWriter.markAsSkipped(pageOptionTokens)
    }

    private fun getSkippedPageOptionTokens(brandToken: Token<BRAND>): Set<String> {
        return transactor.callPrimaryReadOnly { session ->
            WebBridgeSkippedProductQueries.findPageOptionTokensByBrandToken(
                session,
                brandToken,
            ).toSet()
        }
    }

    private fun getImportedPageOptionTokens(brandToken: Token<BRAND>): Set<String> {
        return transactor.callPrimaryReadOnly { session ->
            val importJobTokens = session.createYawnProjectedCriteria(DbCatalogWebBridgeImportJobTable) { job ->
                addEq(job.brandToken, brandToken)
                project(job.token)
            }.list()

            if (importJobTokens.isNotEmpty()) {
                session.createYawnProjectedCriteria(DbCatalogWebBridgeImportJobItemTable) { item ->
                    addIn(item.importJobToken, importJobTokens)
                    addEq(item.status, WebBridgeImportJob.Status.COMPLETED)
                    project(item.sourceItemId)
                }.set()
            } else {
                setOf()
            }
        }
    }
}
