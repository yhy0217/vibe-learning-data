package com.faire.catalogs.products.service

import com.faire.api.DataUpdateStrategy
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenterCollection
import com.faire.catalogs.products.search.indexer.service.IndexedProductBuilder
import com.faire.catalogs.products.search.indexer.service.IndexedProductComparison
import com.faire.catalogs.products.search.indexer.service.IndexedProductShadowComparator
import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncPolicy
import com.faire.catalogs.products.search.indexer.service.SyncIndexRefreshResult
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchShadowComparisonMetric
import com.faire.catalogs.products.search.metrics.ShadowComparisonOperation
import com.faire.catalogs.products.search.metrics.ShadowComparisonResult
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ThreadLocalRandom

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)

private val FULL_SYNC_SCOPES: Set<IndexUpdateRequest.UpdateScope> = IndexUpdateRequest.UpdateScope.entries.toSet()

private const val IS_SEARCHABLE_FIELD = "isSearchable"

/**
 * Writes brand products and keeps their search index fresh.
 *
 * This is the entrypoint every product-write path should use. [ProductManager] performs the database write and
 * returns the wire proto plus an in-transaction search-index sidecar; this service then issues the synchronous
 * brand product search index refresh as a post-write side effect. Keeping the refresh here — rather than inside
 * [ProductManager] — makes search indexing a composable concern later stages build on: for creates and updates it
 * also shadow-compares the new build-from-proto index decision (delete, or the document to write) against what the
 * refresh just wrote, to prove parity before cutover, without changing what is written to Elasticsearch.
 *
 * Deletes also flow through here: [deleteProduct] soft-deletes via [ProductLifecycleStateService] and issues the
 * same synchronous refresh, so create, update, and delete share one post-write indexing seam.
 */
@Singleton
@OpenForTesting
internal class ProductWriteService @Inject constructor(
    private val productManager: ProductManager,
    private val productSearchIndexRefresher: BrandProductSyncSearchIndexRefresher,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val catalogProductFetcher: CatalogProductFetcher,
    private val transactor: Transactor,
    private val settings: Settings,
    private val indexedProductBuilder: IndexedProductBuilder,
    private val indexedProductAugmenterCollection: IndexedProductAugmenterCollection,
    private val indexedProductShadowComparator: IndexedProductShadowComparator,
    private val searchIndexSyncPolicy: SearchIndexSyncPolicy,
    private val searchIndexSyncContext: SearchIndexSyncContext,
) {
    fun createProduct(product: BrandProductUpdate, source: ProductCreationSource): Product =
        createProductWithResult(product, source).product

    fun createProductWithResult(product: BrandProductUpdate, source: ProductCreationSource): ProductCreateResult =
        withSynchronousSearchIndexRefresh(source) {
            val result = productManager.createProductWithResult(product, source)
            if (result.wasCreated) {
                shadowCompareIndexDocument(
                    result.product,
                    result.searchIndexData,
                    refreshSearchIndex(result.product, source),
                    ShadowComparisonOperation.CREATE,
                )
            }
            result
        }

    fun updateProduct(
        product: BrandProductUpdate,
        source: ProductCreationSource? = null,
        pricesStrategy: DataUpdateStrategy = MERGE,
        taxonomyTypeSourceStatus: Status? = null,
    ): Product = updateProductWithResult(product, source, pricesStrategy, taxonomyTypeSourceStatus).product

    fun updateProductWithResult(
        product: BrandProductUpdate,
        source: ProductCreationSource? = null,
        pricesStrategy: DataUpdateStrategy = MERGE,
        taxonomyTypeSourceStatus: Status? = null,
    ): ProductUpdateResult =
        withSynchronousSearchIndexRefresh(source) {
            val result = productManager.updateProductWithResult(product, source, pricesStrategy, taxonomyTypeSourceStatus)
            // Mirror the pre-refactor behavior: updates only refresh the index when a change source is present.
            if (source != null) {
                shadowCompareIndexDocument(
                    result.product,
                    result.searchIndexData,
                    refreshSearchIndex(result.product, source),
                    ShadowComparisonOperation.UPDATE,
                )
            }
            result
        }

    fun deleteProduct(productToken: Token<PRODUCT>, source: ProductCreationSource) {
        withSynchronousSearchIndexRefresh(source) {
            val brandToken = transactor.callPrimaryReadOnly { session ->
                catalogProductFetcher.findByToken(session, productToken).brandToken
            }
            productLifecycleStateService.deleteProduct(productToken, source)
            refreshSearchIndex(brandToken = brandToken, productToken = productToken, source = source)
        }
    }

    /**
     * Declares that this product write's index refresh is handled synchronously (a full refresh) when [source]
     * is indexed synchronously, so the Hibernate listener skips the async job for it. Writes that are not indexed
     * synchronously run unchanged and keep the async path. Follows [SearchIndexSyncPolicy.indexesSynchronously].
     */
    private fun <T> withSynchronousSearchIndexRefresh(source: ProductCreationSource?, block: () -> T): T {
        if (!searchIndexSyncPolicy.indexesSynchronously(source)) {
            return block()
        }
        return searchIndexSyncContext.withSynchronousScopes(FULL_SYNC_SCOPES, block)
    }

    private fun refreshSearchIndex(product: Product, source: ProductCreationSource): SyncIndexRefreshResult =
        refreshSearchIndex(
            brandToken = product.brandToken!!.toToken<BRAND>(),
            productToken = product.token!!.toToken<PRODUCT>(),
            source = source,
        )

    private fun refreshSearchIndex(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
    ): SyncIndexRefreshResult =
        productSearchIndexRefresher.maybeRefreshIndexSynchronouslyReturningResult(
            brandToken = brandToken,
            productToken = productToken,
            source = source,
        )

    /**
     * Shadow stage for the create and update paths: compares what the build-from-proto path would do with what the
     * synchronous refresh just did ([refreshResult]), recording a match/mismatch metric labeled by [operation].
     * Skipped when the refresh wrote nothing, so it rides writes that already index synchronously.
     *
     * The comparison has two parts:
     * - The delete decision: the in-transaction [SearchIndexSupplementalData.isSearchable] verdict against whether
     *   the refresh indexed or deleted the product. This costs no extra reads, so it runs on every shadow-enabled
     *   write; a disagreement is a mismatch on [IS_SEARCHABLE_FIELD], and agreeing deletes are a match.
     * - The document: when both sides index the product, a sampled fraction of writes rebuild the document from
     *   the returned proto + in-transaction sidecar, augment it, and compare it against the document the refresh
     *   wrote. The augmenter rebuild issues its own `callPrimaryReadOnly` reads, more on the update path than on
     *   create, so the sample rate bounds that cost.
     *
     * Runs inline on the request thread rather than on a background executor by design: both sides then derive
     * their inputs in the same in-request window as the current synchronous refresh, so a mismatch reflects a
     * derivation difference rather than timing skew. Runs after the refresh and never changes what was written;
     * failures are swallowed so shadow mode cannot affect the product write. Temporary — removed at cutover, when
     * the separate sync→async move is considered on its own.
     */
    private fun shadowCompareIndexDocument(
        product: Product,
        supplementalData: SearchIndexSupplementalData,
        refreshResult: SyncIndexRefreshResult,
        operation: ShadowComparisonOperation,
    ) {
        val productToken = product.token?.toToken<PRODUCT>() ?: return
        val calculatorDocument = when (refreshResult) {
            is SyncIndexRefreshResult.Indexed -> refreshResult.document
            SyncIndexRefreshResult.Deleted -> null
            SyncIndexRefreshResult.NotRefreshed -> return
        }

        val result = try {
            // Inside the swallow: a failed sampling read (settings) must never propagate into the product write.
            val samplePercentage = settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE)
            if (samplePercentage <= 0) {
                return
            }
            val comparison = when {
                (calculatorDocument != null) != supplementalData.isSearchable ->
                    IndexedProductComparison(matched = false, differingFields = listOf(IS_SEARCHABLE_FIELD))
                calculatorDocument == null -> IndexedProductComparison(matched = true, differingFields = listOf())
                !isSampled(samplePercentage) -> return
                else -> indexedProductShadowComparator.compare(
                    calculatorDocument,
                    rebuildIndexDocument(product, supplementalData),
                )
            }
            if (comparison.matched) {
                ShadowComparisonResult.MATCH
            } else {
                logger.warn(
                    message = "Brand product search shadow index document mismatch",
                    metadata = mapOf(
                        "product_token" to productToken,
                        "operation" to operation,
                        "differing_fields" to comparison.differingFields,
                    ),
                )
                ShadowComparisonResult.MISMATCH
            }
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "Brand product search shadow index comparison failed",
                metadata = mapOf("product_token" to productToken, "operation" to operation),
            )
            ShadowComparisonResult.ERROR
        }

        CatalogsBrandProductSearchShadowComparisonMetric.increment(
            CatalogsBrandProductSearchShadowComparisonMetric.Labels.OPERATION withValue operation,
            CatalogsBrandProductSearchShadowComparisonMetric.Labels.RESULT withValue result,
        )
    }

    private fun isSampled(samplePercentage: Int): Boolean =
        samplePercentage >= 100 || ThreadLocalRandom.current().nextInt(100) < samplePercentage

    private fun rebuildIndexDocument(product: Product, supplementalData: SearchIndexSupplementalData): IndexedProduct =
        indexedProductAugmenterCollection
            .augment(listOf(indexedProductBuilder.build(product, supplementalData)))
            .single()
}
