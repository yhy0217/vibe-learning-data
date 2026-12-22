package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.BESTSELLER
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.CORE_DATA
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.DORMANT_STATUS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.INVENTORY_SIGNALS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.INVENTORY_UNITS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_ISSUES
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PRODUCT_COLLECTIONS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PRODUCT_TAGS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PUBLISH_READINESS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.RELATIVE_POSITION
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.WEB_BRIDGE
import com.faire.catalogs.products.search.indexer.calculators.service.BestsellerUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CollectionsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CoreIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.DormantStatusUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.InventoryQuantityUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityIssuesUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityRecommendationsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ProductTagsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.PublishReadinessUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.RelativePositionUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.toUpdateScopes
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriterWithMetrics
import com.faire.catalogs.products.search.metrics.AsyncFallbackTrigger
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex.Alias
import com.google.inject.Provider
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)
private val slowLogger = SlowLogger(logger)

/**
 * Entrypoint for refreshing the brand product search indexes.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductSearchIndexRefresher @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val brandProductSearchIndexElasticsearchWriter: BrandProductSearchIndexElasticsearchWriterWithMetrics,
    private val indexedProductStateCalculators: Map<CalculatorScope, IndexedProductStateCalculator>,
    private val searchableIndexedProductCalculator: SearchableIndexedProductCalculator,
    private val syncPolicy: SearchIndexSyncPolicy,
    private val searchIndexSyncContext: SearchIndexSyncContext,
    private val brandProductSearchIndexWorkPublisherProvider: Provider<BrandProductSearchIndexWorkPublisher>,
) : BrandProductSearchIndexRefresher, BrandProductSyncSearchIndexRefresher {
    @Trace
    override fun maybeRefreshIndexSynchronously(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
        vararg updateScopes: IndexUpdateRequest.UpdateScope,
    ) {
        refreshIndexSynchronouslyIfEnabled(brandToken, productToken, source, updateScopes)
    }

    override fun refreshIndexes(
        requests: List<IndexUpdateRequest>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
        aliasOverrides: List<String>,
        useReplica: Boolean,
    ) {
        computeAndWrite(
            requests = requests,
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            mode = mode,
            aliasOverrides = aliasOverrides,
            useReplica = useReplica,
        )
    }

    @Trace
    override fun maybeRefreshIndexSynchronouslyReturningResult(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
    ): SyncIndexRefreshResult {
        val result = refreshIndexSynchronouslyIfEnabled(
            brandToken = brandToken,
            productToken = productToken,
            source = source,
            updateScopes = arrayOf(IndexUpdateRequest.UpdateScope.FULL),
        )
        return when (result) {
            is CalculationResult.CreateProductResult -> SyncIndexRefreshResult.Indexed(result.indexedProduct)
            CalculationResult.NotSearchableProductResult -> SyncIndexRefreshResult.Deleted
            is CalculationResult.UpdateProductResult, null -> SyncIndexRefreshResult.NotRefreshed
        }
    }

    /**
     * Shared gate + dispatch for a single-product synchronous refresh: asserts the caller is outside a
     * transaction and, only when [source] is sync-enabled via
     * [BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES], computes and writes
     * [updateScopes] for [productToken] on the calling (request) thread. Returns the [CalculationResult] that was
     * written for [productToken], or `null` when nothing was written. Never throws: a failed write is logged and
     * swallowed (returns `null`) so a search-index failure never breaks the product write that triggered it.
     *
     * The write flushes (`forceFlush = true`) via [IndexRefreshMode.SYNC] but deliberately does not force an
     * Elasticsearch `_refresh`: forcing one blocked the request thread until the ES socket timeout (~30s) under
     * load and shed traffic as 529s, so search visibility instead follows the index's `refresh_interval` (~1s).
     */
    private fun refreshIndexSynchronouslyIfEnabled(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
        updateScopes: Array<out IndexUpdateRequest.UpdateScope>,
    ): CalculationResult? {
        check(!transactor.inTransaction())

        if (!syncPolicy.indexesSynchronously(source)) {
            // The listener's suppression decision and this refresh decision read the sync-source set at slightly
            // different points in the write. If it changed between them, the listener may have already skipped the
            // async refresh for scopes this refresh now declines to handle; record the fallback so the update still
            // lands. A no-op unless synchronous handling was declared.
            enqueueAsyncFallback(productToken, updateScopes.toSet(), AsyncFallbackTrigger.SOURCE_NOT_SYNCHRONOUS)
            return null
        }

        val now = clock.currentTimeMillis()
        return try {
            computeAndWrite(
                requests = listOf(
                    IndexUpdateRequest.of(
                        productToken = productToken,
                        eventTimestampMillis = now,
                        *updateScopes,
                    ),
                ),
                eventTimestampMillis = now,
                jobProcessingStartTimeMillis = now,
                mode = IndexRefreshMode.SYNC,
                aliasOverrides = listOf(),
                useReplica = false,
            )[productToken]
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "Failed to refresh brand product search index synchronously",
                metadata = mapOf(
                    "brand_token" to brandToken,
                    "product_token" to productToken,
                    "source" to source,
                    "update_scopes" to updateScopes,
                ),
            )
            enqueueAsyncFallback(productToken, updateScopes.toSet(), AsyncFallbackTrigger.SYNC_REFRESH_FAILED)
            null
        }
    }

    /**
     * Re-routes the async refresh the listener was told to skip for this write, so a write that is not indexed
     * synchronously — because the sync refresh threw, or because the source is no longer synchronous by the time
     * this runs — degrades to a FULL refresh work record, written in a fresh transaction (this runs post-commit,
     * outside the write transaction), instead of dropping the update. Only writes that declared some of
     * [attemptedScopes] as synchronously handled are re-routed; writes that never declared synchronous handling are
     * untouched (a no-op).
     *
     * Best-effort: this runs from the sync refresh's non-blocking path, so a failure to route the fallback
     * (e.g. the database is unavailable) is swallowed rather than propagated into the
     * already-committed product write. Such a failure is a dropped index update, so it is counted unthrottled
     * (labeled by [trigger]) via [CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric] for alerting, in
     * addition to the throttled log.
     */
    private fun enqueueAsyncFallback(
        productToken: Token<PRODUCT>,
        attemptedScopes: Set<IndexUpdateRequest.UpdateScope>,
        trigger: AsyncFallbackTrigger,
    ) {
        if (attemptedScopes.intersect(searchIndexSyncContext.synchronouslyHandledScopes()).isEmpty()) {
            return
        }
        try {
            transactor.callPrimary { session ->
                brandProductSearchIndexWorkPublisherProvider.get().publishFullRefresh(
                    session,
                    productToken,
                    BrandProductSearchIndexWorkOrigin.SYNC_FALLBACK,
                )
            }
        } catch (e: Exception) {
            CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric.increment(
                CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric.Labels.TRIGGER withValue trigger,
            )
            slowLogger.error(
                key = "brand-product-search-index-async-fallback-enqueue-failed",
                throwable = e,
                messageSupplier = {
                    "Failed to enqueue async fallback for a brand product search index update"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "product_token" to productToken,
                        "attempted_scopes" to attemptedScopes,
                        "trigger" to trigger,
                    )
                },
            )
        }
    }

    /**
     * Runs the calculators for [requests], writes the resulting creates/updates/deletes to Elasticsearch, and
     * returns each product's [CalculationResult]: a full document written as a create (full-document upsert), a
     * partial update, or a delete of a non-searchable product.
     */
    private fun computeAndWrite(
        requests: List<IndexUpdateRequest>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
        aliasOverrides: List<String>,
        useReplica: Boolean,
    ): Map<Token<PRODUCT>, CalculationResult> {
        val scopesByProduct = IndexUpdateRequest.getCalculatorScopesByProduct(requests)

        val allProductTokens = scopesByProduct.keys
        val allRequiredScopes = scopesByProduct.values.flatten().toSet()
        for (scope in allRequiredScopes) {
            indexedProductStateCalculators.getValue(scope).initializeBatchBeforeCalculation(allProductTokens)
        }

        val creates = mutableListOf<IndexedProduct>()
        val updates = mutableListOf<IndexableUpdateProduct>()
        val deletes = mutableListOf<Token<PRODUCT>>()

        // Track scopes for each operation type
        val createScopes = mutableSetOf<IndexUpdateRequest.UpdateScope>()
        val updateScopes = mutableSetOf<IndexUpdateRequest.UpdateScope>()
        val deleteScopes = mutableSetOf<IndexUpdateRequest.UpdateScope>()

        val resultsByProduct = mutableMapOf<Token<PRODUCT>, CalculationResult>()

        for ((productToken, calculatorScopes) in scopesByProduct) {
            val result = calculateProductUpdate(calculatorScopes, productToken, useReplica)
            resultsByProduct[productToken] = result
            when (result) {
                is CalculationResult.NotSearchableProductResult -> {
                    deletes += productToken
                    deleteScopes += calculatorScopes.toUpdateScopes()
                }
                is CalculationResult.UpdateProductResult -> {
                    updates += result.productUpdates
                    updateScopes += calculatorScopes.toUpdateScopes()
                }
                is CalculationResult.CreateProductResult -> {
                    creates += result.indexedProduct
                    createScopes += calculatorScopes.toUpdateScopes()
                }
            }
        }

        brandProductSearchIndexElasticsearchWriter.update(
            indexableUpdateProducts = updates,
            updateScopes = updateScopes,
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            mode = mode,
        )

        brandProductSearchIndexElasticsearchWriter.delete(
            productTokens = deletes,
            updateScopes = deleteScopes,
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            mode = mode,
        )

        brandProductSearchIndexElasticsearchWriter.create(
            indexedProducts = creates,
            updateScopes = createScopes,
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            mode = mode,
            aliasOverrides = aliasOverrides.mapNotNull { runCatching { Alias.valueOf(it) }.getOrNull() },
        )

        return resultsByProduct
    }

    private fun calculateProductUpdate(
        calculatorScopes: Set<CalculatorScope>,
        productToken: Token<PRODUCT>,
        useReplica: Boolean,
    ): CalculationResult {
        val block: KReadOnlySessionCall<CalculationResult> = block@{ session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val isSearchable = searchableIndexedProductCalculator.isProductSearchable(session, dbProduct)
            if (!isSearchable) return@block CalculationResult.NotSearchableProductResult

            val calculatedResult = calculatorScopes.associateWith { calculatorScope ->
                indexedProductStateCalculators.getValue(calculatorScope).calculate(session, dbProduct)
            }

            if (IndexUpdateRequest.UpdateScope.isFullScope(calculatedResult.keys)) {
                CalculationResult.CreateProductResult(
                    indexedProduct = IndexedProduct.of(
                        coreUpdate = calculatedResult.getValue(CORE_DATA) as CoreIndexableUpdateProduct,
                        productTagsUpdate = calculatedResult.getValue(PRODUCT_TAGS) as ProductTagsUpdateProduct,
                        inventoryQuantityUpdate = calculatedResult.getValue(INVENTORY_UNITS)
                            as InventoryQuantityUpdateProduct,
                        inventorySignalsUpdate = calculatedResult.getValue(INVENTORY_SIGNALS)
                            as InventorySignalsUpdateProduct,
                        listingQualityIssuesUpdate = calculatedResult.getValue(LISTING_QUALITY_ISSUES)
                            as ListingQualityIssuesUpdateProduct,
                        listingQualityRecommendationsUpdate = calculatedResult
                            .getValue(LISTING_QUALITY_RECOMMENDATIONS)
                            as ListingQualityRecommendationsUpdateProduct,
                        webBridgeUpdate = calculatedResult.getValue(WEB_BRIDGE) as WebBridgeIndexableUpdateProduct,
                        bestsellerUpdate = calculatedResult.getValue(BESTSELLER) as BestsellerUpdateProduct,
                        collectionsUpdate = calculatedResult.getValue(PRODUCT_COLLECTIONS)
                            as CollectionsUpdateProduct,
                        dormantStatusUpdate = calculatedResult.getValue(DORMANT_STATUS) as DormantStatusUpdateProduct,
                        relativePositionUpdate = calculatedResult.getValue(RELATIVE_POSITION)
                            as RelativePositionUpdateProduct,
                        publishReadinessUpdate = calculatedResult.getValue(PUBLISH_READINESS)
                            as PublishReadinessUpdateProduct,
                    ),
                )
            } else {
                CalculationResult.UpdateProductResult(productUpdates = calculatedResult.values)
            }
        }

        return if (useReplica) transactor.callReplicaReadOnly(block = block) else transactor.callPrimaryReadOnly(block = block)
    }

    internal sealed interface CalculationResult {
        data object NotSearchableProductResult : CalculationResult

        data class CreateProductResult(
            val indexedProduct: IndexedProduct,
        ) : CalculationResult

        data class UpdateProductResult(
            val productUpdates: Collection<IndexableUpdateProduct>,
        ) : CalculationResult
    }
}
