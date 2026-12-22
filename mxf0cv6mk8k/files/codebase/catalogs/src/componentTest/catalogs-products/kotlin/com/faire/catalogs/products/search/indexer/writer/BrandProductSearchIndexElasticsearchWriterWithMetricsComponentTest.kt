package com.faire.catalogs.products.search.indexer.writer

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.CORE_DATA
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope.FULL
import com.faire.catalogs.products.search.indexer.calculators.service.BestsellerUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CollectionsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.CoreIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.DormantStatusUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventoryQuantityUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityIssuesUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityRecommendationsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.ProductTagsUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.PublishReadinessUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.RelativePositionUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.WebBridgeIndexableUpdateProduct
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriterWithMetrics
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchElasticsearchLatencyEventMetric
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric
import com.faire.catalogs.products.search.metrics.ElasticsearchOperationType
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsModule
import com.faire.core.time.TestClock
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.BypassElasticsearchQueryCountCheck
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexElasticsearchWriterWithMetricsComponentTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
        TestMetricsModule,
    )

    @Inject
    private lateinit var writerWithMetrics: BrandProductSearchIndexElasticsearchWriterWithMetrics

    @Inject
    private lateinit var catalogsElasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `create operation records metrics with correct values`() {
        val eventTime = clock.currentTimeMillis() - 2000 // 2 seconds ago
        val jobStartTime = clock.currentTimeMillis() - 1000 // 1 second ago
        val productToken = Token.generate<PRODUCT>().id

        val indexedProduct = createTestIndexedProduct(productToken)

        writerWithMetrics.create(
            indexedProducts = listOf(indexedProduct),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify the product was created
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)

        // Verify end-to-end latency metric
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(2000)

        // Verify processing latency metric
        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(1000)
    }

    @Test
    @RunJobs
    fun `update operation records metrics with correct values`() {
        val productToken = Token.generate<PRODUCT>().id

        // First create a product
        writerWithMetrics.create(
            indexedProducts = listOf(createTestIndexedProduct(productToken)),
            updateScopes = setOf(FULL),
            eventTimestampMillis = clock.currentTimeMillis(),
            jobProcessingStartTimeMillis = clock.currentTimeMillis(),
            mode = IndexRefreshMode.ASYNC,
        )

        // Then update it with specific timing
        val eventTime = clock.currentTimeMillis() - 1500 // 1.5 seconds ago
        val jobStartTime = clock.currentTimeMillis() - 500 // 0.5 seconds ago

        val updateProduct = CoreIndexableUpdateProduct(
            token = productToken,
            lifecycleState = DRAFT,
            state = NOT_FOR_SALE,
            brandToken = "b_updated",
            productCreatedAt = DateTime(2001, 1, 1, 0, 0).millis,
            productUpdatedAt = DateTime(2001, 2, 1, 0, 0).millis,
            name = "Updated Product Name",
            preorderable = true,
            backorderable = true,
            expectedShipDate = DateTime(2001, 3, 1, 0, 0).millis,
            taxonomyTypeToken = "tt_updated",
            options = listOf(),
        )

        writerWithMetrics.update(
            indexableUpdateProducts = listOf(updateProduct),
            updateScopes = setOf(CORE_DATA),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify end-to-end latency metric for UPDATE
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.UPDATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue CORE_DATA,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(1500) // Single recorded value

        // Verify processing latency metric for UPDATE
        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.UPDATE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue CORE_DATA,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(500) // Single recorded value
    }

    @Test
    @RunJobs
    fun `delete operation records metrics with correct values`() {
        val productToken = Token.generate<PRODUCT>().id

        // First create a product
        writerWithMetrics.create(
            indexedProducts = listOf(createTestIndexedProduct(productToken)),
            updateScopes = setOf(FULL),
            eventTimestampMillis = clock.currentTimeMillis(),
            jobProcessingStartTimeMillis = clock.currentTimeMillis(),
            mode = IndexRefreshMode.ASYNC,
        )

        // Then delete it with specific timing
        val eventTime = clock.currentTimeMillis() - 3000 // 3 seconds ago
        val jobStartTime = clock.currentTimeMillis() - 800 // 0.8 seconds ago

        writerWithMetrics.delete(
            productTokens = listOf(productToken.toToken()),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify the product was deleted
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        // Verify end-to-end latency metric for DELETE
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.DELETE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(3000) // Single recorded value

        // Verify processing latency metric for DELETE
        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.DELETE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
            .hasCountOf(1)
            .hasSumValueOf(800) // Single recorded value
    }

    @Test
    @RunJobs
    @BypassElasticsearchQueryCountCheck
    fun `empty collections do not record metrics`() {
        val eventTime = clock.currentTimeMillis() - 1000
        val jobStartTime = clock.currentTimeMillis() - 500

        // Empty create
        writerWithMetrics.create(
            indexedProducts = listOf(),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Empty update
        writerWithMetrics.update(
            indexableUpdateProducts = listOf(),
            updateScopes = setOf(CORE_DATA),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Empty delete
        writerWithMetrics.delete(
            productTokens = listOf(),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // No metrics should be recorded for empty operations
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withAnyLabels()
            .recordedNoMetrics()

        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    @RunJobs
    fun `metrics record different update scopes correctly`() {
        val productToken = Token.generate<PRODUCT>().id

        // Create a product first
        writerWithMetrics.create(
            indexedProducts = listOf(createTestIndexedProduct(productToken)),
            updateScopes = setOf(FULL),
            eventTimestampMillis = clock.currentTimeMillis(),
            jobProcessingStartTimeMillis = clock.currentTimeMillis(),
            mode = IndexRefreshMode.ASYNC,
        )

        val eventTime = clock.currentTimeMillis()
        val jobStartTime = clock.currentTimeMillis()

        // Update with CORE_DATA scope
        val updateProduct = CoreIndexableUpdateProduct(
            token = productToken,
            lifecycleState = DRAFT,
            state = NOT_FOR_SALE,
            brandToken = "b_1",
            productCreatedAt = DateTime(2000, 1, 1, 0, 0).millis,
            productUpdatedAt = DateTime(2000, 2, 1, 0, 0).millis,
            name = "Updated Product",
            preorderable = false,
            backorderable = false,
            expectedShipDate = null,
            taxonomyTypeToken = null,
            options = listOf(),
        )

        writerWithMetrics.update(
            indexableUpdateProducts = listOf(updateProduct),
            updateScopes = setOf(CORE_DATA),
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify both FULL scope (from create) and CORE_DATA scope (from update) metrics exist
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()

        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.UPDATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue CORE_DATA,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    @RunJobs
    fun `multiple operations accumulate metric values correctly`() {
        // Create multiple products with known timing
        val product1Token = Token.generate<PRODUCT>().id
        val product2Token = Token.generate<PRODUCT>().id

        val baseTime = clock.currentTimeMillis()
        val eventTime1 = baseTime - 1000 // 1 second ago
        val jobStartTime1 = baseTime - 500 // 0.5 seconds ago

        // First operation
        writerWithMetrics.create(
            indexedProducts = listOf(createTestIndexedProduct(product1Token)),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime1,
            jobProcessingStartTimeMillis = jobStartTime1,
            mode = IndexRefreshMode.ASYNC,
        )

        // Advance clock slightly for second operation
        clock.advance(100)
        val eventTime2 = clock.currentTimeMillis() - 2000 // 2 seconds ago from new time
        val jobStartTime2 = clock.currentTimeMillis() - 800 // 0.8 seconds ago from new time

        // Second operation
        writerWithMetrics.create(
            indexedProducts = listOf(createTestIndexedProduct(product2Token)),
            updateScopes = setOf(FULL),
            eventTimestampMillis = eventTime2,
            jobProcessingStartTimeMillis = jobStartTime2,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify that we have 2 recorded metrics for CREATE operations
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(2)
            // First operation: 1000ms, Second operation after 100ms advance: 2000ms
            // So sum should be 3000ms total
            .hasSumValueOf(3000)
            .hasMinValueOf(1000) // The shorter latency (first operation)
            .hasMaxValueOf(2000) // The longer latency (second operation)

        // Also verify the job processing latency accumulates correctly
        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(2)
            // First operation: 500ms, Second operation after 100ms advance: 800ms
            // So sum should be 1300ms total
            .hasSumValueOf(1300)
            .hasMinValueOf(500) // The shorter latency (first operation)
            .hasMaxValueOf(800) // The longer latency (second operation)
    }

    @Test
    @RunJobs
    fun `multiple scopes in single operation records metrics for each scope`() {
        val productToken = Token.generate<PRODUCT>().id
        val eventTime = clock.currentTimeMillis() - 1000 // 1 second ago
        val jobStartTime = clock.currentTimeMillis() - 500 // 0.5 seconds ago

        val indexedProduct = createTestIndexedProduct(productToken)

        // Pass multiple scopes to trigger metrics for each
        writerWithMetrics.create(
            indexedProducts = listOf(indexedProduct),
            updateScopes = setOf(FULL, CORE_DATA), // Multiple
            eventTimestampMillis = eventTime,
            jobProcessingStartTimeMillis = jobStartTime,
            mode = IndexRefreshMode.ASYNC,
        )

        // Verify the product was created
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)

        // Verify metrics were recorded for FULL scope
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(1)
            .hasSumValueOf(1000)

        // Verify metrics were recorded for CORE_DATA scope
        assertThatMetric(CatalogsBrandProductSearchElasticsearchLatencyEventMetric)
            .withLabels(
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE
                    withValue CORE_DATA,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(1)
            .hasSumValueOf(1000)

        // Verify processing latency metrics were recorded for both scopes
        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue FULL,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(1)
            .hasSumValueOf(500)

        assertThatMetric(CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric)
            .withLabels(
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue ElasticsearchOperationType.CREATE,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue CORE_DATA,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue IndexRefreshMode.ASYNC,
            )
            .hasCountOf(1)
            .hasSumValueOf(500)
    }

    private fun createTestIndexedProduct(productToken: String): IndexedProduct {
        return IndexedProduct.of(
            coreUpdate = CoreIndexableUpdateProduct(
                token = productToken,
                lifecycleState = DRAFT,
                state = NOT_FOR_SALE,
                brandToken = "b_1",
                productCreatedAt = DateTime(2000, 1, 1, 0, 0).millis,
                productUpdatedAt = DateTime(2000, 2, 1, 0, 0).millis,
                expectedShipDate = DateTime(2000, 3, 1, 0, 0).millis,
                name = "Test Product",
                taxonomyTypeToken = "tt_1",
                backorderable = false,
                preorderable = false,
                options = listOf(),
            ),
            productTagsUpdate = ProductTagsUpdateProduct(
                token = productToken,
                brandProductTags = listOf("test-tag"),
            ),
            inventoryQuantityUpdate = InventoryQuantityUpdateProduct(
                token = productToken,
                totalOnHandQuantity = 50L,
                totalAvailableQuantity = null,
            ),
            inventorySignalsUpdate = InventorySignalsUpdateProduct(
                token = productToken,
                inventoryStatus = null,
                isSellingFast = false,
            ),
            listingQualityIssuesUpdate = ListingQualityIssuesUpdateProduct(
                token = productToken,
                listingQualityIssues = listOf(ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY),
            ),
            listingQualityRecommendationsUpdate = ListingQualityRecommendationsUpdateProduct(
                token = productToken,
                listingQualityRecommendations = listOf(ProductListingQualityRecommendation.Type.DESCRIPTION),
            ),
            webBridgeUpdate = WebBridgeIndexableUpdateProduct(
                token = productToken,
                webBridgeImportJobToken = "wbi_1",
            ),
            bestsellerUpdate = BestsellerUpdateProduct(
                token = productToken,
                isBrandBestseller = false,
            ),
            collectionsUpdate = CollectionsUpdateProduct(
                token = productToken,
                productBasedCollectionTokens = listOf(),
            ),
            dormantStatusUpdate = DormantStatusUpdateProduct(
                token = productToken,
                isDormant = false,
            ),
            relativePositionUpdate = RelativePositionUpdateProduct(
                token = productToken,
                makerRelativePosition = null,
            ),
            publishReadinessUpdate = PublishReadinessUpdateProduct(
                token = productToken,
                isReadyToPublish = null,
            ),
        )
    }
}
