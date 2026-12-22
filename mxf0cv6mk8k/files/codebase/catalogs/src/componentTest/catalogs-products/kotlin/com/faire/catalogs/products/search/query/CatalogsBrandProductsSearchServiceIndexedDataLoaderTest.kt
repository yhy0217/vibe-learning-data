package com.faire.catalogs.products.search.query

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.query.filters.service.CatalogsElasticsearchBrandProductQueryBuilder
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceIndexedDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService.GetProductsRequest
import com.faire.catalogs.products.service.BrandProductsSearchService.InternalProductFilters
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSearchFilter
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.TestClock
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.UserRole
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.Comparator
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductFilter.Type
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.proto.product.GetBrandProductsRequest.SortBy.A_TO_Z
import com.faire.proto.product.GetBrandProductsRequest.SortBy.BEST_SCORE_FIRST
import com.faire.proto.product.GetBrandProductsRequest.SortBy.BEST_SCORE_LAST
import com.faire.proto.product.GetBrandProductsRequest.SortBy.CREATED_FIRST
import com.faire.proto.product.GetBrandProductsRequest.SortBy.LAST_MODIFIED
import com.faire.proto.product.GetBrandProductsRequest.SortBy.PUBLISHED_FIRST
import com.faire.proto.product.GetBrandProductsRequest.SortBy.Z_TO_A
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@Suppress("LargeClass")
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsBrandProductsSearchServiceIndexedDataLoaderTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var indexedDataLoader: CatalogsBrandProductsSearchServiceIndexedDataLoader

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var inventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var publishReadinessFactory: DbCatalogProductPublishReadiness.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fulfillmentStrategyService: ProductOptionFulfillmentStrategyService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent

    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)

        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )
    }

    @Test
    @RunJobs
    fun `queryProducts with empty filters returns all products`() {
        val createdProducts = List(3) {
            brandUserTester.createProduct(
                productBuilderProvider.get().setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        elasticsearchTestHelper.indexProducts(createdProducts)

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(),
            overrideLocaleKey = null,
        )

        with(indexedDataLoader.queryProducts(request)) {
            assertThat(products).hasSize(3)
            assertThat(totalCount).isEqualTo(3)
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(createdProducts.map { it.token })
        }
    }

    @Test
    @RunJobs
    fun `queryProducts returns correctly sorted products for each SortBy option`() {
        val product1 = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("A Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        clock.advance(1, TimeUnit.DAYS)

        val product2 = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("B Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        clock.advance(1, TimeUnit.DAYS)

        val product3 = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("C Product")
                .setLifecycleState(Product.LifecycleState.DRAFT)
                .getDraftProduct(brand.token.id),
        ).product!!

        elasticsearchTestHelper.indexProducts(listOf(product1, product2, product3))

        // Test for A_TO_Z sort (alphabetical ascending)
        val resultsAtoZ = indexedDataLoader.queryProducts(createRequest(A_TO_Z)).products.map { it.token }
        assertThat(resultsAtoZ).containsExactly(product1.token, product2.token, product3.token)

        // Test for Z_TO_A sort (alphabetical descending)
        val resultsZtoA = indexedDataLoader.queryProducts(createRequest(Z_TO_A)).products.map { it.token }
        assertThat(resultsZtoA).containsExactly(product3.token, product2.token, product1.token)

        // Test for LAST_MODIFIED sort (by updatedAt descending)
        val resultsLastModified = indexedDataLoader.queryProducts(createRequest(LAST_MODIFIED)).products.map { it.token }
        // product3 has the most recent timestamp, then product2, then product1
        assertThat(resultsLastModified).containsExactly(product3.token, product2.token, product1.token)

        // Test for PUBLISHED_FIRST sort (published products first, then by creation date descending)
        val resultsPublishedFirst =
            indexedDataLoader.queryProducts(createRequest(PUBLISHED_FIRST)).products.map { it.token }
        // Published products first (product1 and product2 are PUBLISHED), then draft products (product3)
        // Among published, sorted by creation date: product2 (newer) then product1 (older)
        assertThat(resultsPublishedFirst).containsExactly(product1.token, product2.token, product3.token)

        // Test for CREATED_FIRST sort (by createdAt descending)
        val resultsCreatedFirst = indexedDataLoader.queryProducts(createRequest(CREATED_FIRST)).products.map { it.token }
        // Newest created first: product3, then product2, then product1
        assertThat(resultsCreatedFirst).containsExactly(product3.token, product2.token, product1.token)

        // Test for legacy sort options (both fall back to alphabetical sort)
        val resultsBestScoreFirst =
            indexedDataLoader.queryProducts(createRequest(BEST_SCORE_FIRST)).products.map { it.token }
        assertThat(resultsBestScoreFirst).containsExactly(product1.token, product2.token, product3.token)

        val resultsBestScoreLast =
            indexedDataLoader.queryProducts(createRequest(BEST_SCORE_LAST)).products.map { it.token }
        assertThat(resultsBestScoreLast).containsExactly(product1.token, product2.token, product3.token)
    }

    @Test
    @RunJobs
    fun `getCountsByRequestedState returns correct counts for all state categories`() {
        // Create products with different states
        // DRAFT products
        val draftProducts = (1..3).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Draft Product ${index + 1}")
                    .setLifecycleState(Product.LifecycleState.DRAFT)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        // ACTIVE products (published, for sale, with inventory, not backordered)
        val activeProducts = (1..2).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Active Product ${index + 1}")
                    .setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .addProductOptions(
                        ProductOption(
                            availableUnits = 10L,
                            variations = listOf(ProductVariation("color", "red")),
                            wholesalePriceCents = 10_00L,
                            retailPriceCents = 20_00L,
                        ),
                    )
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        // OUT_OF_STOCK products (published, for sale, no inventory)
        val outOfStockProducts = (1..4).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Out Of Stock Product ${index + 1}")
                    .setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .addProductOptions(
                        ProductOption(
                            availableUnits = 0L,
                            variations = listOf(ProductVariation("color", "blue")),
                            wholesalePriceCents = 10_00L,
                            retailPriceCents = 20_00L,
                        ),
                    )
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        // BACKORDERED products (published, backordered)
        val backorderedDateMillis = clock.currentDateTime().plusDays(20).millis
        val backorderedProducts = (1..5).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Backordered Product ${index + 1}")
                    .setBackorderedUntilDate(backorderedDateMillis)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        // INACTIVE/UNPUBLISHED products
        val inactiveProducts = (1..1).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Inactive Product ${index + 1}")
                    .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        val allProducts = draftProducts + activeProducts + outOfStockProducts + backorderedProducts + inactiveProducts
        elasticsearchTestHelper.indexProducts(allProducts)

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(),
            overrideLocaleKey = null,
        )

        val stateCounts = indexedDataLoader.getCountsByRequestedState(request)

        // Verify counts for each state category
        assertThat(stateCounts[StateCategory.DRAFT]).isEqualTo(3L)
        assertThat(stateCounts[StateCategory.ACTIVE]).isEqualTo(2L)
        assertThat(stateCounts[StateCategory.OUT_OF_STOCK]).isEqualTo(4L)
        assertThat(stateCounts[StateCategory.BACKORDERED]).isEqualTo(5L)
        assertThat(stateCounts[StateCategory.INACTIVE]).isEqualTo(1L)
        assertThat(stateCounts[StateCategory.PUBLISHED]).isEqualTo(11L) // activeProducts + outOfStockProducts + backorderedProducts
        assertThat(stateCounts[StateCategory.UNPUBLISHED]).isEqualTo(1L)

        // Make sure we have all valid state categories covered
        assertThat(stateCounts.keys).containsExactlyInAnyOrderElementsOf(
            CatalogsElasticsearchBrandProductQueryBuilder.STATE_CATEGORIES,
        )
    }

    @Test
    @RunJobs
    fun `getProductTaxonomyTypes returns correct taxonomy types`() {
        // Create test taxonomy types
        val taxonomyType1 = adminUser.createTaxonomyType("Jewelry")
        val taxonomyType2 = adminUser.createTaxonomyType("Apparel")

        // Create products with different taxonomy types
        val jewelryProducts = (1..3).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Jewelry Product $index")
                    .setTaxonomyType(taxonomyType1)
                    .setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        val apparelProducts = (1..2).map { index ->
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setName("Apparel Product $index")
                    .setTaxonomyType(taxonomyType2)
                    .setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }

        val allProducts = jewelryProducts + apparelProducts
        elasticsearchTestHelper.indexProducts(allProducts)

        // Test with no filters
        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(),
            overrideLocaleKey = null,
        )

        val taxonomyTypes = indexedDataLoader.getProductTaxonomyTypes(request) { wireAdapter }

        // Verify returned taxonomy types
        assertThat(taxonomyTypes).hasSize(2)
        assertThat(taxonomyTypes.map { it.token }).containsExactlyInAnyOrder(
            taxonomyType1.token,
            taxonomyType2.token,
        )

        // Test with text filter
        val jewelryRequest = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(query = "Jewelry"),
            overrideLocaleKey = null,
        )

        val jewelryTaxonomyTypes = indexedDataLoader.getProductTaxonomyTypes(jewelryRequest) { wireAdapter }

        // Verify only jewelry taxonomy type is returned
        assertThat(jewelryTaxonomyTypes).hasSize(1)
        assertThat(jewelryTaxonomyTypes.first().token).isEqualTo(taxonomyType1.token)
    }

    @Test
    @RunJobs
    fun `queryProducts with state LOW_STOCK returns only products whose signal row says LOW_STOCK`() {
        val lowStockProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Low Stock Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val inStockProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("In Stock Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        // `noSignalProduct` intentionally has no row in product_inventory_signals.
        val noSignalProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("No Signal Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        createInventorySignals(
            productToken = lowStockProduct.token!!.toToken(),
            inventoryStatus = ProductInventoryStatus.LOW_STOCK,
        )
        createInventorySignals(
            productToken = inStockProduct.token!!.toToken(),
            inventoryStatus = ProductInventoryStatus.IN_STOCK,
        )

        elasticsearchTestHelper.indexProducts(listOf(lowStockProduct, inStockProduct, noSignalProduct))

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(state = StateCategory.LOW_STOCK),
            overrideLocaleKey = null,
        )

        with(indexedDataLoader.queryProducts(request)) {
            assertThat(products).hasSize(1)
            assertThat(totalCount).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(lowStockProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `queryProducts with state SELLING_FAST returns only products whose signal row has isSellingFast = true`() {
        val sellingFastProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Selling Fast Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val slowProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Slow Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val noSignalProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("No Signal Product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        createInventorySignals(
            productToken = sellingFastProduct.token!!.toToken(),
            inventoryStatus = ProductInventoryStatus.IN_STOCK,
            isSellingFast = true,
        )
        createInventorySignals(
            productToken = slowProduct.token!!.toToken(),
            inventoryStatus = ProductInventoryStatus.IN_STOCK,
            isSellingFast = false,
        )

        elasticsearchTestHelper.indexProducts(listOf(sellingFastProduct, slowProduct, noSignalProduct))

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(state = StateCategory.SELLING_FAST),
            overrideLocaleKey = null,
        )

        with(indexedDataLoader.queryProducts(request)) {
            assertThat(products).hasSize(1)
            assertThat(totalCount).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(sellingFastProduct.token)
        }
    }

    @Test
    @RunJobs
    fun `queryProducts with IS_READY_TO_PUBLISH filter splits drafts by their readiness row`() {
        val readyDraft = createDraft("Ready draft")
        val draftMissingInfo = createDraft("Draft missing info")
        val draftNotComputed = createDraft("Draft not computed")
        val publishedProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Published product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        setPublishReadiness(readyDraft, isReadyToPublish = true)
        setPublishReadiness(draftMissingInfo, isReadyToPublish = false)
        setPublishReadiness(draftNotComputed, isReadyToPublish = null)

        elasticsearchTestHelper.indexProducts(listOf(readyDraft, draftMissingInfo, draftNotComputed, publishedProduct))

        assertThat(queryProductTokens(isReadyToPublish = true)).containsExactly(readyDraft.token)
        assertThat(queryProductTokens(isReadyToPublish = false))
            .containsExactlyInAnyOrder(draftMissingInfo.token, draftNotComputed.token)
    }

    private fun createDraft(name: String): Product = brandUserTester.createProduct(
        productBuilderProvider.get()
            .setName(name)
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .getDraftProduct(brand.token.id),
    ).product!!

    private fun setPublishReadiness(product: Product, isReadyToPublish: Boolean?) {
        val productToken = product.token!!.toToken<PRODUCT>()
        val computedLaterThanAnyRecompute = DateTime(clock.currentTimeMillis()).plusHours(1)
        transactor.callPrimary { session ->
            val existing = ProductPublishReadinessQueries.findByTokenOrNull(session, productToken)
            when {
                isReadyToPublish == null -> existing?.let(session::delete)
                existing != null -> existing.update(isReadyToPublish, computedLaterThanAnyRecompute)
                else -> publishReadinessFactory.create(session, productToken, isReadyToPublish, computedLaterThanAnyRecompute)
            }
        }
    }

    private fun queryProductTokens(isReadyToPublish: Boolean): List<String?> {
        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.IS_READY_TO_PUBLISH,
                        comparator = Comparator.EQUAL_TO,
                        type = Type.BOOLEAN,
                        booleanValue = isReadyToPublish,
                    ),
                ),
            ),
            overrideLocaleKey = null,
        )
        return indexedDataLoader.queryProducts(request).products.map { it.token }
    }

    /**
     * Helper method to create request with a specific sort option
     */
    private fun createRequest(sortBy: SortBy): GetProductsRequest {
        return GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = sortBy,
            productFilters = InternalProductFilters(),
            overrideLocaleKey = null,
        )
    }

    private fun createInventorySignals(
        productToken: Token<PRODUCT>,
        inventoryStatus: ProductInventoryStatus = ProductInventoryStatus.UNKNOWN,
        isSellingFast: Boolean = false,
    ) {
        transactor.callPrimary { session ->
            val existing = ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
            if (existing != null) {
                existing.updateInventorySignals(
                    inventoryStatus = inventoryStatus,
                    isSellingFast = isSellingFast,
                )
                session.update(existing)
            } else {
                inventorySignalsFactory.create(
                    session = session,
                    productToken = productToken,
                    inventoryStatus = inventoryStatus,
                    isSellingFast = isSellingFast,
                )
            }
        }
    }

    @Test
    @RunJobs
    fun `queryProducts with FULFILLED_BY_FAIRE filter returns products with at least one FBF option`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)
        val pureFbbProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Brand fulfilled product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val mixedProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Mixed fulfillment product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .addProductOption(listOf(ProductVariation("Color", "Color 0")))
                .addProductOption(listOf(ProductVariation("Color", "Color 1")))
                .getDraftProduct(brand.token.id),
        ).product!!
        val allFbfProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("All FBF product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .addProductOption(listOf(ProductVariation("Color", "Color 0")))
                .addProductOption(listOf(ProductVariation("Color", "Color 1")))
                .getDraftProduct(brand.token.id),
        ).product!!

        setFulfillmentStrategies(
            listOf(pureFbbProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND) +
                listOf(mixedProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE) +
                allFbfProduct.options.map { it.token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE },
        )

        elasticsearchTestHelper.indexProducts(listOf(pureFbbProduct, mixedProduct, allFbfProduct))

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.FULFILLED_BY,
                        comparator = Comparator.EQUAL_TO,
                        type = Type.STRING,
                        stringValue = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name,
                    ),
                ),
            ),
            overrideLocaleKey = null,
        )

        with(indexedDataLoader.queryProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                mixedProduct.token,
                allFbfProduct.token,
            )
            assertThat(products.map { it.token }).doesNotContain(pureFbbProduct.token)
            assertThat(totalCount).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `queryProducts with FULFILLED_BY_BRAND filter returns brand-fulfilled and mixed-strategy products`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)
        val pureFbbProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Brand fulfilled only")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val mixedProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Mixed fulfillment product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .addProductOption(listOf(ProductVariation("Color", "Color 0")))
                .addProductOption(listOf(ProductVariation("Color", "Color 1")))
                .getDraftProduct(brand.token.id),
        ).product!!
        val allFbfProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("All FBF product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .addProductOption(listOf(ProductVariation("Color", "Color 0")))
                .addProductOption(listOf(ProductVariation("Color", "Color 1")))
                .getDraftProduct(brand.token.id),
        ).product!!

        setFulfillmentStrategies(
            listOf(pureFbbProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND) +
                listOf(mixedProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE) +
                allFbfProduct.options.map { it.token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE },
        )

        elasticsearchTestHelper.indexProducts(listOf(pureFbbProduct, mixedProduct, allFbfProduct))

        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.FULFILLED_BY,
                        comparator = Comparator.EQUAL_TO,
                        type = Type.STRING,
                        stringValue = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND.name,
                    ),
                ),
            ),
            overrideLocaleKey = null,
        )

        with(indexedDataLoader.queryProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                pureFbbProduct.token,
                mixedProduct.token,
            )
            assertThat(products.map { it.token }).doesNotContain(allFbfProduct.token)
            assertThat(totalCount).isEqualTo(2)
        }
    }

    @Test
    @RunJobs
    fun `queryProducts treats multi-location options as fulfilled by Faire`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)
        val brandFulfilledProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Brand fulfilled product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val multiLocationProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Multi-location product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        setFulfillmentStrategies(
            listOf(
                brandFulfilledProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                multiLocationProduct.options.first().token!! to
                    ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
            ),
        )

        elasticsearchTestHelper.indexProducts(listOf(brandFulfilledProduct, multiLocationProduct))

        assertThat(queryFulfilledBy(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE))
            .containsExactly(multiLocationProduct.token)
        assertThat(queryFulfilledBy(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND))
            .containsExactly(brandFulfilledProduct.token)
    }

    @Test
    @RunJobs
    fun `queryProducts ignores FULFILLED_BY filters for brands with multi-location FBF enabled`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, true)
        val brandFulfilledProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Brand fulfilled product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!
        val multiLocationProduct = brandUserTester.createProduct(
            productBuilderProvider.get()
                .setName("Multi-location product")
                .setLifecycleState(Product.LifecycleState.PUBLISHED)
                .getDraftProduct(brand.token.id),
        ).product!!

        setFulfillmentStrategies(
            listOf(
                brandFulfilledProduct.options.first().token!! to ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                multiLocationProduct.options.first().token!! to
                    ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION,
            ),
        )

        elasticsearchTestHelper.indexProducts(listOf(brandFulfilledProduct, multiLocationProduct))

        listOf(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE, ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            .forEach { strategy ->
                assertThat(queryFulfilledBy(strategy))
                    .containsExactlyInAnyOrder(brandFulfilledProduct.token, multiLocationProduct.token)
            }
    }

    private fun queryFulfilledBy(strategy: ProductOptionFulfillmentStrategy): List<String?> {
        val request = GetProductsRequest(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            sortBy = A_TO_Z,
            productFilters = InternalProductFilters(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = ProductViewColumn.FULFILLED_BY,
                        comparator = Comparator.EQUAL_TO,
                        type = Type.STRING,
                        stringValue = strategy.name,
                    ),
                ),
            ),
            overrideLocaleKey = null,
        )
        return indexedDataLoader.queryProducts(request).products.map { it.token }
    }

    private fun setFulfillmentStrategies(
        updates: List<Pair<String, ProductOptionFulfillmentStrategy>>,
    ) {
        fulfillmentStrategyService.updateFulfillmentStrategies(
            updates.map { (productOptionToken, fulfillmentStrategy) ->
                UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken,
                    fulfillmentStrategy = fulfillmentStrategy,
                )
            },
        )
    }

    // =========================================================================
    // getPaginatedProducts tests
    // =========================================================================

    @Test
    @RunJobs
    fun `getPaginatedProducts returns first page with totalCount`() {
        val createdProducts = List(5) {
            brandUserTester.createProduct(
                productBuilderProvider.get()
                    .setLifecycleState(Product.LifecycleState.PUBLISHED)
                    .getDraftProduct(brand.token.id),
            ).product!!
        }
        elasticsearchTestHelper.indexProducts(createdProducts)

        val page1 = getPaginatedProducts(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 3,
        )

        assertThat(page1.results).hasSize(3)
        assertThat(page1.totalCount).isEqualTo(5)
        assertThat(createdProducts.map { it.token }).containsAll(page1.results.map { it.token })
    }

    @Test
    @RunJobs
    fun `getPaginatedProducts shipping window filter removes ES flat-AND false positive via option-level re-check`() {
        // Elasticsearch stores option arrays flat (non-nested), so a query for
        // (expectedShipDate=X AND expectedShipWindowDays=14) will match a product that has
        // Option A {date=X, window=7} and Option B {date=Y, window=14}
        //
        // X comes from array slot 0 and 14 comes from array slot 1.
        // No single option has both so no match expected
        val dateA = clock.currentDateTime().plusDays(30)
        val dateB = clock.currentDateTime().plusDays(60)

        val falsePositiveProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("color", "red")),
                orderabilityType = PREORDER,
                expectedShipDate = dateA,
                expectedShipWindowDays = 7,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("color", "blue")),
                orderabilityType = PREORDER,
                expectedShipDate = dateB,
                expectedShipWindowDays = 14,
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(falsePositiveProduct))

        // Use the stored (normalized) date of option A, paired with window=14 (from option B)
        val optionA = falsePositiveProduct.options.first { it.expectedShipWindowDays == 7L }
        val crossMatchedWindow = ShippingWindow.from(optionA.expectedShipDate!!, 14L)!!

        val result = getPaginatedProducts(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            selectabilityFilter = ProductSelectabilityFilter(
                excludeNotForSaleProducts = false,
                preorderFilter = PreorderFilter.ALL,
                shippingWindow = crossMatchedWindow,
            ),
            returnUnselectableProducts = false,
        )

        // ES returns the product as a false positive, but the DB-level re-check filters it out.
        assertThat(result.results).isEmpty()
        assertThat(result.totalCount).isEqualTo(0L)
    }

    @Test
    @RunJobs
    fun `getPaginatedProducts with returnUnselectableProducts puts selectable products before unselectable`() {
        val selectableProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setName("Selectable")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("color", "red")),
                orderabilityType = PREORDER,
                expectedShipWindowDays = 7,
            )
            .build(brand)

        val unselectableProduct = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setName("Unselectable")
            .build(brand)

        // Index unselectable first so a sort-unaware query would return it before selectable
        elasticsearchTestHelper.indexProducts(listOf(unselectableProduct, selectableProduct))

        // Read the stored date back from the product (normalized by the creation flow)
        val storedOption = selectableProduct.options.first()
        val shippingWindow = ShippingWindow.from(storedOption.expectedShipDate!!, storedOption.expectedShipWindowDays?.toLong())!!

        val result = getPaginatedProducts(
            brandToken = brand.token,
            pageNumber = 1,
            pageSize = 10,
            selectabilityFilter = ProductSelectabilityFilter(
                excludeNotForSaleProducts = false,
                preorderFilter = PreorderFilter.ALL,
                shippingWindow = shippingWindow,
            ),
            returnUnselectableProducts = true,
        )

        assertThat(result.totalCount).isEqualTo(2)
        assertThat(result.results).hasSize(2)
        assertThat(result.results.first().token).isEqualTo(selectableProduct.token)
        assertThat(result.results.last().token).isEqualTo(unselectableProduct.token)
    }

    // =========================================================================
    // getPaginatedProducts helper
    // =========================================================================

    private fun getPaginatedProducts(
        brandToken: Token<BRAND> = brand.token,
        pageNumber: Int = 1,
        pageSize: Int = 10,
        query: String? = null,
        prefixMatchSkuOnly: Boolean = false,
        enableOptionLevelFiltering: Boolean = false,
        selectabilityFilter: ProductSelectabilityFilter = ProductSelectabilityFilter.DEFAULT,
        returnUnselectableProducts: Boolean = false,
        searchFilter: ProductSearchFilter = ProductSearchFilter.DEFAULT,
        sortBy: SearchEligibleProductsRequest.SortBy? = null,
    ): QueryResultWithTotalCount<Product> = indexedDataLoader.getPaginatedProducts(
        brandToken = brandToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
        query = query,
        prefixMatchSkuOnly = prefixMatchSkuOnly,
        enableOptionLevelFiltering = enableOptionLevelFiltering,
        selectabilityFilter = selectabilityFilter,
        returnUnselectableProducts = returnUnselectableProducts,
        searchFilter = searchFilter,
        sortBy = sortBy,
    )
}
