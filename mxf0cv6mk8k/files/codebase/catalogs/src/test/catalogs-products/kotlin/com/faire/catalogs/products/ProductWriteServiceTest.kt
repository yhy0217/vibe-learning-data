package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.search.indexer.service.BrandProductSyncSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenterCollection
import com.faire.catalogs.products.search.indexer.service.IndexedProductBuilder
import com.faire.catalogs.products.search.indexer.service.IndexedProductShadowComparator
import com.faire.catalogs.products.search.indexer.service.SearchIndexSupplementalData
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncContext
import com.faire.catalogs.products.search.indexer.service.SearchIndexSyncPolicy
import com.faire.catalogs.products.search.indexer.service.SyncIndexRefreshResult
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchShadowComparisonMetric
import com.faire.catalogs.products.search.metrics.ShadowComparisonOperation
import com.faire.catalogs.products.search.metrics.ShadowComparisonResult
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.service.ProductCreateResult
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.products.service.ProductUpdateResult
import com.faire.catalogs.products.service.ProductWriteService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Unit tests for [ProductWriteService]. Verifies it delegates the write to [ProductManager] and issues the
 * brand product search index refresh as a post-write side effect only when the write actually indexes: creates
 * refresh only when a product was inserted, updates refresh only when a change source is present. Deletes
 * soft-delete via [ProductLifecycleStateService] and refresh the index for the deleted product.
 *
 * The delete-decision half of the shadow comparison is covered here; the document half needs real augmenters and
 * is covered end-to-end by CatalogsProductShadowIndexComparisonTest.
 */
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductWriteServiceTest {
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val source = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE
    private val sidecar = SearchIndexSupplementalData(
        untranslatedProductName = "widget",
        optionData = mapOf(),
        isSearchable = true,
    )
    private val product = Product(token = productToken.id, brandToken = brandToken.id)
    private val update = BrandProductUpdate(brandToken = brandToken.id)

    private val productManager: ProductManager = mockk()
    private val refresher = RecordingRefresher()
    private val productLifecycleStateService: ProductLifecycleStateService = mockk()
    private val catalogProductFetcher: CatalogProductFetcher = mockk()
    private val transactor: Transactor = mockk()
    private val settings: Settings = mockk()
    private val indexedProductBuilder: IndexedProductBuilder = mockk()
    private val indexedProductAugmenterCollection: IndexedProductAugmenterCollection = mockk()
    private val indexedProductShadowComparator: IndexedProductShadowComparator = mockk()
    private val searchIndexSyncPolicy: SearchIndexSyncPolicy = mockk(relaxed = true)
    private val searchIndexSyncContext = SearchIndexSyncContext()
    private val service = ProductWriteService(
        productManager,
        refresher,
        productLifecycleStateService,
        catalogProductFetcher,
        transactor,
        settings,
        indexedProductBuilder,
        indexedProductAugmenterCollection,
        indexedProductShadowComparator,
        searchIndexSyncPolicy,
        searchIndexSyncContext,
    )

    @Test
    fun `create refreshes the search index when a product was inserted`() {
        every { productManager.createProductWithResult(update, source) } returns
            ProductCreateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                wasCreated = true,
                searchIndexData = sidecar,
            )

        val result = service.createProductWithResult(update, source)

        assertThat(result.product).isEqualTo(product)
        assertThat(result.searchIndexData).isEqualTo(sidecar)
        assertThat(refresher.refreshCalls).containsExactly(
            RefreshCall(brandToken, productToken, source),
        )
    }

    @Test
    fun `create does not refresh when the product was not inserted`() {
        every { productManager.createProductWithResult(update, source) } returns
            ProductCreateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                wasCreated = false,
                searchIndexData = sidecar,
            )

        service.createProductWithResult(update, source)

        assertThat(refresher.refreshCalls).isEmpty()
    }

    @Test
    fun `update refreshes the search index when a change source is present`() {
        every { productManager.updateProductWithResult(update, source, any(), any()) } returns
            ProductUpdateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                searchIndexData = sidecar,
            )

        service.updateProduct(update, source)

        assertThat(refresher.refreshCalls).containsExactly(
            RefreshCall(brandToken, productToken, source),
        )
    }

    @Test
    fun `update does not refresh when there is no change source`() {
        every { productManager.updateProductWithResult(update, null, any(), any()) } returns
            ProductUpdateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                searchIndexData = sidecar,
            )

        service.updateProduct(update, source = null)

        assertThat(refresher.refreshCalls).isEmpty()
    }

    @Test
    fun `delete soft-deletes the product and refreshes the search index`() {
        val session: ReadSession = mockk(relaxed = true)
        every { transactor.callPrimaryReadOnly<Token<BRAND>>(any(), any()) } answers {
            secondArg<(ReadSession) -> Token<BRAND>>().invoke(session)
        }
        val dbProduct: DbCatalogProduct = mockk()
        every { dbProduct.brandToken } returns brandToken
        every { catalogProductFetcher.findByToken(session, productToken) } returns dbProduct
        val deletedProducts = mutableListOf<Pair<Token<PRODUCT>, ProductCreationSource?>>()
        every { productLifecycleStateService.deleteProduct(any<Token<PRODUCT>>(), any()) } answers {
            deletedProducts += firstArg<Token<PRODUCT>>() to secondArg()
        }

        service.deleteProduct(productToken, source)

        // The change source must be threaded through so the resulting change-history entry isn't attributed
        // to "unknown" (FD-350994) — it is not enough for it to reach the search-index refresh below.
        assertThat(deletedProducts).containsExactly(productToken to source)
        assertThat(refresher.refreshCalls).containsExactly(
            RefreshCall(brandToken, productToken, source),
        )
    }

    @Test
    fun `shadow comparison matches when both sides delete a non-searchable product`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE) } returns 100
        refresher.result = SyncIndexRefreshResult.Deleted
        stubCreate(sidecar.copy(isSearchable = false))

        service.createProductWithResult(update, source)

        // MATCH (not ERROR) also shows no document was rebuilt: the builder mock has no stubs and would throw.
        assertShadowComparison(ShadowComparisonOperation.CREATE, ShadowComparisonResult.MATCH)
    }

    @Test
    fun `shadow comparison mismatches when only the refresh indexes the product`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE) } returns 100
        refresher.result = SyncIndexRefreshResult.Indexed(indexedProduct())
        stubUpdate(sidecar.copy(isSearchable = false))

        service.updateProduct(update, source)

        assertShadowComparison(ShadowComparisonOperation.UPDATE, ShadowComparisonResult.MISMATCH)
    }

    @Test
    fun `shadow comparison mismatches when only the refresh deletes the product`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE) } returns 100
        refresher.result = SyncIndexRefreshResult.Deleted
        stubUpdate(sidecar)

        service.updateProduct(update, source)

        assertShadowComparison(ShadowComparisonOperation.UPDATE, ShadowComparisonResult.MISMATCH)
    }

    @Test
    fun `shadow comparison does not run when the sample percentage is zero`() {
        every { settings.get(BRAND_FACING_PRODUCT_SEARCH_SHADOW_COMPARE_SAMPLE_PERCENTAGE) } returns 0
        refresher.result = SyncIndexRefreshResult.Deleted
        stubUpdate(sidecar)

        service.updateProduct(update, source)

        assertThatMetric(CatalogsBrandProductSearchShadowComparisonMetric)
            .withLabels(
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.OPERATION.withAnyValue,
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.RESULT.withAnyValue,
            )
            .recordedNoMetrics()
    }

    private fun stubCreate(searchIndexData: SearchIndexSupplementalData) {
        every { productManager.createProductWithResult(update, source) } returns
            ProductCreateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                wasCreated = true,
                searchIndexData = searchIndexData,
            )
    }

    private fun stubUpdate(searchIndexData: SearchIndexSupplementalData) {
        every { productManager.updateProductWithResult(update, source, any(), any()) } returns
            ProductUpdateResult(
                product = product,
                wireResult = WireResult.Wired(product),
                searchIndexData = searchIndexData,
            )
    }

    private fun indexedProduct(): IndexedProduct = IndexedProduct(
        token = productToken.id,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        state = Product.State.FOR_SALE,
        brandToken = brandToken.id,
        webBridgeImportJobToken = null,
        productCreatedAt = 0L,
        productUpdatedAt = 0L,
        expectedShipDate = null,
        name = "widget",
        taxonomyTypeToken = null,
        brandProductTags = listOf(),
        totalOnHandQuantity = null,
        listingQualityIssues = listOf(),
        listingQualityRecommendations = listOf(),
        backorderable = false,
        preorderable = false,
        options = listOf(),
    )

    private fun assertShadowComparison(operation: ShadowComparisonOperation, result: ShadowComparisonResult) {
        assertThatMetric(CatalogsBrandProductSearchShadowComparisonMetric)
            .withLabels(
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.OPERATION withValue operation,
                CatalogsBrandProductSearchShadowComparisonMetric.Labels.RESULT withValue result,
            )
            .hasCountOf(1)
    }
}

private data class RefreshCall(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val source: ProductCreationSource,
)

/**
 * Records the refresh calls the service issues without using MockK's disallowed `verify`, and returns [result].
 */
private class RecordingRefresher : BrandProductSyncSearchIndexRefresher {
    val refreshCalls = mutableListOf<RefreshCall>()
    var result: SyncIndexRefreshResult = SyncIndexRefreshResult.NotRefreshed

    override fun maybeRefreshIndexSynchronouslyReturningResult(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
    ): SyncIndexRefreshResult {
        refreshCalls += RefreshCall(brandToken, productToken, source)
        return result
    }
}
