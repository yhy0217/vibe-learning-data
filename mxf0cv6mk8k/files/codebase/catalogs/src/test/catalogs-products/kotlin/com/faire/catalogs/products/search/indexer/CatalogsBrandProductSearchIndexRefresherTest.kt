package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkOrigin
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkPublisher
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher.CalculationResult
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncPolicy
import com.faire.catalogs.products.search.indexer.service.SyncIndexRefreshResult
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriterWithMetrics
import com.faire.catalogs.products.search.metrics.AsyncFallbackTrigger
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Unit coverage for [CatalogsBrandProductSearchIndexRefresher]'s synchronous refresh gate.
 *
 * The happy path — gating, indexing, and the returned document — is covered end-to-end by the integration test.
 * This isolates two paths that are awkward to exercise against real Elasticsearch: a failure while computing or
 * writing the document must be logged and swallowed so it never breaks the product write that triggered it, and
 * the synchronous path must dispatch the Elasticsearch write in [IndexRefreshMode.SYNC] (which flushes the write
 * but does not force a request-thread-blocking `_refresh`).
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@ExtendWith(TestMetricsExtension::class)
internal class CatalogsBrandProductSearchIndexRefresherTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val source = ProductCreationSource(
        createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        createdBy = Product.CreatedBy.BRAND,
        createdByUserToken = Token.generate(),
    )
    private val syncPolicy = mockk<SearchIndexSyncPolicy>()
    private val searchIndexSyncContext = SearchIndexSyncContext()
    private val recorded = mutableListOf<Pair<Token<PRODUCT>, BrandProductSearchIndexWorkOrigin>>()
    private val workPublisher = mockk<BrandProductSearchIndexWorkPublisher> {
        every { publishFullRefresh(any(), any(), any()) } answers {
            recorded += secondArg<Token<PRODUCT>>() to thirdArg<BrandProductSearchIndexWorkOrigin>()
        }
    }
    private val transactor = mockk<Transactor> {
        every { inTransaction() } returns false
        every { callPrimary<Unit>(any(), any()) } answers { secondArg<KSessionCall<Unit>>().invoke(mockk()) }
    }

    // An empty calculator map makes the compute/write path throw as soon as the gate opens, standing in for any
    // failure raised while indexing; the refresh must swallow it rather than propagate it to the product write.
    private val refresher = CatalogsBrandProductSearchIndexRefresher(
        clock = mockk(relaxed = true),
        transactor = transactor,
        brandProductSearchIndexElasticsearchWriter = mockk(),
        indexedProductStateCalculators = mapOf(),
        searchableIndexedProductCalculator = mockk(),
        syncPolicy = syncPolicy,
        searchIndexSyncContext = searchIndexSyncContext,
        brandProductSearchIndexWorkPublisherProvider = Provider { workPublisher },
    )

    @BeforeEach
    fun setUp() {
        TestErrorAppender.reset()
        every { syncPolicy.indexesSynchronously(source) } returns true
    }

    @Test
    fun `sync refresh swallows failures and logs them so the product write is not broken`() {
        assertThatCode {
            refresher.maybeRefreshIndexSynchronously(
                brandToken,
                productToken,
                source,
                IndexUpdateRequest.UpdateScope.FULL,
            )
        }.doesNotThrowAnyException()

        val logged = TestErrorAppender.takeLastEntry()
        assertThat(logged?.message).isEqualTo("Failed to refresh brand product search index synchronously")
        assertThat(logged?.throwable).isNotNull()
    }

    @Test
    fun `sync refresh returning result reports nothing refreshed when the write fails`() {
        assertThat(
            refresher.maybeRefreshIndexSynchronouslyReturningResult(brandToken, productToken, source),
        ).isEqualTo(SyncIndexRefreshResult.NotRefreshed)
    }

    @Test
    fun `sync refresh failure records the fallback refresh as a sync fallback`() {
        searchIndexSyncContext.withSynchronousScopes(setOf(IndexUpdateRequest.UpdateScope.FULL)) {
            refresher.maybeRefreshIndexSynchronously(
                brandToken,
                productToken,
                source,
                IndexUpdateRequest.UpdateScope.FULL,
            )
        }

        assertThat(recorded).containsExactly(productToken to BrandProductSearchIndexWorkOrigin.SYNC_FALLBACK)
    }

    @Test
    fun `sync refresh declined for a no-longer-synchronous source records the fallback for declared scopes`() {
        every { syncPolicy.indexesSynchronously(source) } returns false

        searchIndexSyncContext.withSynchronousScopes(setOf(IndexUpdateRequest.UpdateScope.FULL)) {
            refresher.maybeRefreshIndexSynchronously(
                brandToken,
                productToken,
                source,
                IndexUpdateRequest.UpdateScope.FULL,
            )
        }

        assertThat(recorded).containsExactly(productToken to BrandProductSearchIndexWorkOrigin.SYNC_FALLBACK)
    }

    @Test
    fun `sync refresh declined for a non-synchronous source without declared scopes does not record a fallback`() {
        every { syncPolicy.indexesSynchronously(source) } returns false

        refresher.maybeRefreshIndexSynchronously(
            brandToken,
            productToken,
            source,
            IndexUpdateRequest.UpdateScope.FULL,
        )

        assertThat(recorded).isEmpty()
    }

    @Test
    fun `sync refresh does not throw when recording the async fallback itself fails`() {
        every { workPublisher.publishFullRefresh(any(), any(), any()) } throws RuntimeException("database unavailable")

        assertThatCode {
            searchIndexSyncContext.withSynchronousScopes(setOf(IndexUpdateRequest.UpdateScope.FULL)) {
                refresher.maybeRefreshIndexSynchronously(
                    brandToken,
                    productToken,
                    source,
                    IndexUpdateRequest.UpdateScope.FULL,
                )
            }
        }.doesNotThrowAnyException()

        assertThatMetric(CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric)
            .withLabels(
                CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric.Labels.TRIGGER
                    withValue AsyncFallbackTrigger.SYNC_REFRESH_FAILED,
            )
            .hasCountOf(1)
    }

    @Test
    fun `async fallback enqueue failure on a no-longer-synchronous source is counted under SOURCE_NOT_SYNCHRONOUS`() {
        every { syncPolicy.indexesSynchronously(source) } returns false
        every { workPublisher.publishFullRefresh(any(), any(), any()) } throws RuntimeException("database unavailable")

        assertThatCode {
            searchIndexSyncContext.withSynchronousScopes(setOf(IndexUpdateRequest.UpdateScope.FULL)) {
                refresher.maybeRefreshIndexSynchronously(
                    brandToken,
                    productToken,
                    source,
                    IndexUpdateRequest.UpdateScope.FULL,
                )
            }
        }.doesNotThrowAnyException()

        assertThatMetric(CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric)
            .withLabels(
                CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric.Labels.TRIGGER
                    withValue AsyncFallbackTrigger.SOURCE_NOT_SYNCHRONOUS,
            )
            .hasCountOf(1)
    }

    @Test
    fun `synchronous refresh dispatches the Elasticsearch write in SYNC mode`() {
        val writer = mockk<BrandProductSearchIndexElasticsearchWriterWithMetrics>(relaxed = true)
        val transactor = mockk<Transactor>()
        every { transactor.inTransaction() } returns false
        // Stub the read-only calculation to a full-document create so the create write path is reached without a
        // database.
        every {
            transactor.callPrimaryReadOnly<CalculationResult>(any(), any())
        } returns CalculationResult.CreateProductResult(mockk<IndexedProduct>())

        var dispatchedMode: IndexRefreshMode? = null
        every { writer.create(any(), any(), any(), any(), any(), any()) } answers { dispatchedMode = arg(4) }

        val refresher = CatalogsBrandProductSearchIndexRefresher(
            clock = mockk(relaxed = true),
            transactor = transactor,
            brandProductSearchIndexElasticsearchWriter = writer,
            indexedProductStateCalculators = CalculatorScope.entries.associateWith { mockk(relaxed = true) },
            searchableIndexedProductCalculator = mockk(),
            syncPolicy = syncPolicy,
            searchIndexSyncContext = searchIndexSyncContext,
            brandProductSearchIndexWorkPublisherProvider = Provider { mockk(relaxed = true) },
        )

        refresher.maybeRefreshIndexSynchronously(
            brandToken,
            productToken,
            source,
            IndexUpdateRequest.UpdateScope.FULL,
        )

        assertThat(dispatchedMode).isEqualTo(IndexRefreshMode.SYNC)
    }

    companion object {
        init {
            Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())
        }
    }
}
