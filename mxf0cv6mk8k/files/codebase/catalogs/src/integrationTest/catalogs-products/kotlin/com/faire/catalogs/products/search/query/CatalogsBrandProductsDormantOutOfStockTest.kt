package com.faire.catalogs.products.search.query

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.dormant_status_sync.ProductDormantStatusUpsertJob
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getBrandProducts
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkHandler
import com.faire.catalogs.products.search.indexer.service.CatalogsBrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.indexer.writer.service.BrandProductSearchIndexElasticsearchWriterWithMetrics
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.dataimport.ImportedEntityJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.search.elasticsearch.Indexable
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexer.ElasticsearchMultiIndexer
import com.faire.search.elasticsearch.indexer.IndexableUpdate
import com.faire.search.elasticsearch.indexer.RefreshStrategy
import com.faire.settings.SettingsMutator
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.gson.JsonPrimitive
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val RESTOCKED_UNITS = 10L
private const val BACKORDER_DAYS = 20

/**
 * Drives dormant out-of-stock products through the real async indexing path: Hibernate listener, recorded index
 * refresh work, and the real work handler and refresher writing to Elasticsearch. The shared test modules bind a
 * no-op refresher, so this class rebinds the real one, and drains the recorded work and the job queue after each
 * committed write the way the workers would.
 */
private object RealAsyncIndexingModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductSearchIndexRefresher>().to<CatalogsBrandProductSearchIndexRefresher>()
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsDormantOutOfStockTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        FakeBrandProductSearchIndexWork.overriding(
            Modules.override(TestCatalogsRealElasticsearchModule).with(RealAsyncIndexingModule),
        ),
    )

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var elasticsearchWriter: BrandProductSearchIndexElasticsearchWriterWithMetrics

    @Inject
    private lateinit var elasticsearchMultiIndexer: ElasticsearchMultiIndexer

    @Inject
    private lateinit var importedEntityJobHandler: ImportedEntityJobHandler

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var workHandler: BrandProductSearchIndexWorkHandler

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES, listOf())

        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `restocking a dormant out-of-stock product reindexes the sale state the dormant composition reads`() {
        val product = createPublishedProduct(availableUnits = 0L)
        syncDormantStatus(product, isDormantEligible = true)

        with(indexedDocument(product)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(isDormant).isTrue()
        }

        restock(product)

        with(indexedDocument(product)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(isDormant).isTrue()
        }
    }

    @Test
    fun `OOS card count and list exclude dormant-eligible out-of-stock products`() {
        val dormant = createPublishedProduct(availableUnits = 0L)
        val notDormant = createPublishedProduct(availableUnits = 0L)
        val withoutRow = createPublishedProduct(availableUnits = 0L)
        val dormantBackordered = createBackorderedProduct()
        syncDormantStatus(dormant, isDormantEligible = true)
        syncDormantStatus(notDormant, isDormantEligible = false)
        syncDormantStatus(dormantBackordered, isDormantEligible = true)

        assertThat(outOfStockCount()).isEqualTo(2L)
        assertThat(outOfStockListTokens()).containsExactlyInAnyOrder(notDormant.token, withoutRow.token)
        assertThat(stateCount(GetBrandProductsRequest.StateCategory.BACKORDERED)).isEqualTo(1L)
    }

    @Test
    fun `OOS card count and list are unchanged when the gate is off`() {
        settingsMutator.writeSingleValue(EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927, false)
        val dormant = createPublishedProduct(availableUnits = 0L)
        val notDormant = createPublishedProduct(availableUnits = 0L)
        syncDormantStatus(dormant, isDormantEligible = true)

        assertThat(outOfStockCount()).isEqualTo(2L)
        assertThat(outOfStockListTokens()).containsExactlyInAnyOrder(dormant.token, notDormant.token)
    }

    @Test
    fun `OOS card still counts a document indexed before isDormant existed`() {
        val product = createPublishedProduct(availableUnits = 0L)
        syncDormantStatus(product, isDormantEligible = true)
        assertThat(outOfStockCount()).isEqualTo(0L)

        clearDormantField(product)

        assertThat(outOfStockCount()).isEqualTo(1L)
        assertThat(outOfStockListTokens()).containsExactly(product.token)
    }

    @Test
    fun `a restocked dormant product leaves the OOS card and lands in ACTIVE`() {
        val product = createPublishedProduct(availableUnits = 0L)
        syncDormantStatus(product, isDormantEligible = true)
        assertThat(outOfStockCount()).isEqualTo(0L)

        restock(product)

        assertThat(outOfStockCount()).isEqualTo(0L)
        assertThat(stateCount(GetBrandProductsRequest.StateCategory.ACTIVE)).isEqualTo(1L)
    }

    @Test
    fun `an out-of-stock product returns to the OOS card when its dormancy eligibility clears`() {
        val product = createPublishedProduct(availableUnits = 0L)
        syncDormantStatus(product, isDormantEligible = true)
        assertThat(outOfStockCount()).isEqualTo(0L)

        syncDormantStatus(product, isDormantEligible = false)

        assertThat(outOfStockCount()).isEqualTo(1L)
        assertThat(outOfStockListTokens()).containsExactly(product.token)
    }

    private fun createPublishedProduct(availableUnits: Long): Product = createAndIndex(
        productBuilderProvider.get()
            .setName("Product")
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addProductOptions(
                ProductOption(
                    availableUnits = availableUnits,
                    variations = listOf(ProductVariation("color", "red")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                ),
            )
            .getDraftProduct(brand.token.id),
    )

    private fun createBackorderedProduct(): Product = createAndIndex(
        productBuilderProvider.get()
            .setName("Backordered product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(BACKORDER_DAYS).millis)
            .getDraftProduct(brand.token.id),
    )

    private fun createAndIndex(draft: Product): Product {
        val product = brandUserTester.createProduct(draft).product!!
        drainAsyncIndexing()
        return product
    }

    private fun syncDormantStatus(product: Product, isDormantEligible: Boolean) {
        clock.advance(Duration.ofMinutes(1))
        importedEntityJobHandler.handle(
            ProductDormantStatusUpsertJob(
                records = listOf(
                    mapOf(
                        "product_token" to JsonPrimitive(product.token!!),
                        "is_dormant_eligible" to JsonPrimitive(isDormantEligible),
                        "computed_at" to JsonPrimitive(DateTime(clock.currentTimeMillis()).toString()),
                    ),
                ),
            ),
        )
        drainAsyncIndexing()
    }

    private fun restock(product: Product) {
        brandUserTester.updateProduct(
            product.copy(options = product.options.map { it.copy(availableUnits = RESTOCKED_UNITS) }),
        )
        drainAsyncIndexing()
    }

    private fun drainAsyncIndexing() {
        jobPublisher.processAndClearJobs()
        brandProductSearchIndexWork.drainInto(workHandler)
        elasticsearchWriter.refreshIndex()
    }

    private fun getBrandProducts(state: BrandProductsFilterRequest.StateCategory? = null): GetBrandProductsResponse =
        brandUserTester.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(state = state),
            ),
        )

    private fun stateCount(stateCategory: GetBrandProductsRequest.StateCategory): Long? =
        getBrandProducts().totalResultsByState[stateCategory.name]

    private fun outOfStockCount(): Long? = stateCount(GetBrandProductsRequest.StateCategory.OUT_OF_STOCK)

    private fun outOfStockListTokens(): List<String?> =
        getBrandProducts(BrandProductsFilterRequest.StateCategory.OUT_OF_STOCK).products.map { it.token }

    private fun clearDormantField(product: Product) {
        elasticsearchMultiIndexer.updateBatch(
            elasticsearchIndexType = ElasticsearchIndexType.PRODUCTS,
            updates = elasticsearchMultiIndexer.createIndexingUpdateRequest(
                listOf(IndexableUpdate(product.token!!, mapOf(IndexedProduct.IS_DORMANT to null))),
                indexingRequestedAt = clock.currentInstant(),
            ),
            indexableClass = PreDormantFieldDocument::class,
            refreshStrategy = RefreshStrategy.ForceFlush(),
        )
        elasticsearchWriter.refreshIndex()
    }

    private fun indexedDocument(product: Product): IndexedProduct {
        return elasticsearchTestHelper.searchProducts().single { it.id == product.token }.document
    }

    private data class PreDormantFieldDocument(override val token: String, val isDormant: Boolean?) : Indexable
}
