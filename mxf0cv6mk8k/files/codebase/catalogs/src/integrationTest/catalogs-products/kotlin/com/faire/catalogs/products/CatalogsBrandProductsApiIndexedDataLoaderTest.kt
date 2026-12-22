package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.endpoint.GetBrandProductsAction
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.products.search.query.service.CatalogsBrandProductsSearchServiceIndexedDataLoader
import com.faire.catalogs.products.service.BrandProductsSearchService
import com.faire.catalogs.taxonomy.createTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.runIfNotNull
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.web_bridge.WebBridgeImportJob
import com.faire.test.RunJobs
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.faire.web_bridge.createWebBridgeImportJob
import com.faire.web_bridge.createWebBridgeImportJobItem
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
@Suppress("LargeClass")
internal class CatalogsBrandProductsApiIndexedDataLoaderTest {
    // Create inline module to override the SearchDataLoader binding
    private val indexedOnlyDataLoaderModule = object : KAbstractModule() {
        override fun configure() {
            // Use LinkedBindingBuilder.toInstance() to override the existing binding
            binder().bind(BrandProductsSearchService.SearchDataLoader::class.java)
                .toProvider(object : Provider<BrandProductsSearchService.SearchDataLoader> {
                    @Inject
                    private lateinit var indexedDataLoader: CatalogsBrandProductsSearchServiceIndexedDataLoader

                    override fun get(): BrandProductsSearchService.SearchDataLoader {
                        return indexedDataLoader
                    }
                })
                .asEagerSingleton()
        }
    }

    @MiskTestModule
    private val module = Modules.override(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    ).with(
        indexedOnlyDataLoaderModule,
        FakeAmazonDynamoDbModule(useRealDynamo = false),
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var taxonomyType: TaxonomyType
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create()

        val taxonomyTypeEvent = adminUser.createTaxonomyType("Test Category")
        taxonomyType = TaxonomyType(token = taxonomyTypeEvent.token)
    }

    @Test
    @RunJobs
    fun `indexed data loader returns product in search results`() {
        // Create a test product
        val product = brandUser.createProduct(
            productTemplate("Test Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the product in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(product))

        // Test basic search
        val brandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(brandRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().name).isEqualTo("Test Product")
            assertThat(products.first().token).isEqualTo(product.token)
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles text search correctly`() {
        // Create test products with different names
        val product1 = brandUser.createProduct(
            productTemplate("Apple Watch", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val product2 = brandUser.createProduct(
            productTemplate("Banana Phone", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(product1, product2))

        // Test text search for "Apple"
        val appleSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Apple",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(appleSearchRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Apple Watch")
        }

        // Test text search for "Phone"
        val phoneSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Phone",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(phoneSearchRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Banana Phone")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles state filtering correctly`() {
        // Create products with different states
        val publishedProduct = brandUser.createProduct(
            productTemplate("Published Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftProduct = brandUser.createProduct(
            productTemplate("Draft Product", LifecycleState.DRAFT, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(publishedProduct, draftProduct))

        // Test published state filter
        val publishedRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(state = StateCategory.PUBLISHED),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(publishedRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Published Product")
        }

        // Test draft state filter
        val draftRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(state = StateCategory.DRAFT),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(draftRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Draft Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles sorting correctly`() {
        // Create products with different names to test sorting
        val productA = brandUser.createProduct(
            productTemplate("A Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Wait before creating next product to ensure different timestamps
        clock.advance(1, TimeUnit.HOURS)

        val productB = brandUser.createProduct(
            productTemplate("B Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        clock.advance(1, TimeUnit.HOURS)

        val productC = brandUser.createProduct(
            productTemplate("C Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(productA, productB, productC))

        // Test A to Z sorting
        val aToZRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            sortBy = GetBrandProductsRequest.SortBy.A_TO_Z,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(aToZRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactly("A Product", "B Product", "C Product")
        }

        // Test Z to A sorting
        val zToARequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            sortBy = GetBrandProductsRequest.SortBy.Z_TO_A,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(zToARequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactly("C Product", "B Product", "A Product")
        }

        // Test last modified sorting
        val lastModifiedRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            sortBy = GetBrandProductsRequest.SortBy.LAST_MODIFIED,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(lastModifiedRequest)) {
            assertThat(products).hasSize(3)
            // Most recently modified first
            assertThat(products.map { it.name }).containsExactly("C Product", "B Product", "A Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles brand product filters correctly`() {
        // Create test products
        val product1 = brandUser.createProduct(
            productTemplate("Special Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val product2 = brandUser.createProduct(
            productTemplate("Regular Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(product1, product2))

        // Test product name filter
        val filterRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        comparator = BrandProductFilter.Comparator.STARTS_WITH,
                        type = BrandProductFilter.Type.STRING,
                        stringValue = "Special",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(filterRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Special Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader returns correct pagination info`() {
        // Create 10 test products
        val products = (1..10).map { index ->
            brandUser.createProduct(
                productTemplate("Test Product $index", LifecycleState.PUBLISHED, brand.token),
            ).product!!
        }

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(products)

        // Test pagination - page 1 with 3 items per page
        val page1Request = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            brandToken = brand.token.id,
        )

        val page1Response = brandUser.action<GetBrandProductsAction>().getBrandProducts(page1Request)
        assertThat(page1Response.products).hasSize(3)
        assertThat(page1Response.paginationData!!.totalResults).isEqualTo(10)
        assertThat(page1Response.paginationData!!.pageCount).isEqualTo(4) // 10 items, 3 per page = 4 pages
        assertThat(page1Response.nextRequest).isNotNull()
        assertThat(page1Response.nextRequest!!.paginationData!!.pageNumber).isEqualTo(2)

        // Test pagination - page 2 with 3 items per page
        val page2Request = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 2, pageSize = 3),
            brandToken = brand.token.id,
        )

        val page2Response = brandUser.action<GetBrandProductsAction>().getBrandProducts(page2Request)
        assertThat(page2Response.products).hasSize(3)
        assertThat(page2Response.paginationData!!.totalResults).isEqualTo(10)
        assertThat(page2Response.nextRequest).isNotNull()
        assertThat(page2Response.nextRequest!!.paginationData!!.pageNumber).isEqualTo(3)

        // Make sure page 1 and page 2 return different products
        val page1ProductTokens = page1Response.products.map { it.token }
        val page2ProductTokens = page2Response.products.map { it.token }
        assertThat(page1ProductTokens).doesNotContainAnyElementsOf(page2ProductTokens)
    }

    @Test
    @RunJobs
    fun `indexed data loader correctly handles zero-based paging internally`() {
        // Create test products
        val products = (1..5).map { index ->
            brandUser.createProduct(
                productTemplate("Zero-based Paging Test $index", LifecycleState.PUBLISHED, brand.token),
            ).product!!
        }

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(products)

        // The API uses 1-based paging, but the indexed loader uses 0-based paging internally
        val request = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
            brandToken = brand.token.id,
        )

        val response = brandUser.action<GetBrandProductsAction>().getBrandProducts(request)
        assertThat(response.products).hasSize(5)
        assertThat(response.paginationData!!.totalResults).isEqualTo(5)
    }

    @Test
    @RunJobs
    fun `indexed data loader correctly counts products by state in totalResultsByState`() {
        // Create products with different states
        val publishedProduct = brandUser.createProduct(
            productTemplate("Published Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val publishedProduct2 = brandUser.createProduct(
            productTemplate("Published Product 2", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftProduct = brandUser.createProduct(
            productTemplate("Draft Product", LifecycleState.DRAFT, brand.token),
        ).product!!

        val unpublishedProduct = brandUser.createProduct(
            productTemplate("Unpublished Product", LifecycleState.UNPUBLISHED, brand.token),
        ).product!!

        // Create another brand with its own products
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand)

        val otherBrandPublished = anotherBrandUser.createProduct(
            productTemplate("Other Brand Published", LifecycleState.PUBLISHED, anotherBrand.token),
        ).product!!

        val otherBrandDraft = anotherBrandUser.createProduct(
            productTemplate("Other Brand Draft", LifecycleState.DRAFT, anotherBrand.token),
        ).product!!

        // Index all products in Elasticsearch
        elasticsearchTestHelper.indexProducts(
            listOf(
                publishedProduct,
                publishedProduct2,
                draftProduct,
                unpublishedProduct,
                otherBrandPublished,
                otherBrandDraft,
            ),
        )

        val allProductsRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        val allProductsResponse = brandUser.action<GetBrandProductsAction>().getBrandProducts(allProductsRequest)

        assertThat(allProductsResponse.paginationData?.totalResults).isEqualTo(4)

        assertThat(allProductsResponse.totalResultsByState.getOrDefault(StateCategory.PUBLISHED.name, 0)).isEqualTo(2)
        assertThat(allProductsResponse.totalResultsByState.getOrDefault(StateCategory.DRAFT.name, 0)).isEqualTo(1)
        assertThat(allProductsResponse.totalResultsByState.getOrDefault(StateCategory.UNPUBLISHED.name, 0)).isEqualTo(1)

        val publishedOnlyRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                state = StateCategory.PUBLISHED,
            ),
        )

        val publishedOnlyResponse = brandUser.action<GetBrandProductsAction>().getBrandProducts(publishedOnlyRequest)

        assertThat(publishedOnlyResponse.products).hasSize(2)
        assertThat(publishedOnlyResponse.paginationData?.totalResults).isEqualTo(2)

        assertThat(publishedOnlyResponse.totalResultsByState.getOrDefault(StateCategory.PUBLISHED.name, 0)).isEqualTo(2)
        assertThat(publishedOnlyResponse.totalResultsByState.getOrDefault(StateCategory.DRAFT.name, 0)).isEqualTo(1)
        assertThat(publishedOnlyResponse.totalResultsByState.getOrDefault(StateCategory.UNPUBLISHED.name, 0)).isEqualTo(
            1,
        )

        val otherBrandRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = anotherBrand.token.id,
        )

        val otherBrandResponse = anotherBrandUser.action<GetBrandProductsAction>().getBrandProducts(otherBrandRequest)

        assertThat(otherBrandResponse.paginationData?.totalResults).isEqualTo(2)
        assertThat(otherBrandResponse.totalResultsByState.getOrDefault(StateCategory.PUBLISHED.name, 0)).isEqualTo(1)
        assertThat(otherBrandResponse.totalResultsByState.getOrDefault(StateCategory.DRAFT.name, 0)).isEqualTo(1)
        assertThat(otherBrandResponse.totalResultsByState.getOrDefault(StateCategory.UNPUBLISHED.name, 0)).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `indexed data loader handles date filtering correctly`() {
        val initialTimeMillis = clock.currentTimeMillis()

        // Create a product at initial time
        val oldProduct = brandUser.createProduct(
            productTemplate("Old Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        clock.advance(7, TimeUnit.DAYS)
        val middleTimeMillis = clock.currentTimeMillis()

        // Create a product at middle time
        val middleProduct = brandUser.createProduct(
            productTemplate("Middle Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        clock.advance(7, TimeUnit.DAYS)
        val recentTimeMillis = clock.currentTimeMillis()

        // Create a product at recent time
        val recentProduct = brandUser.createProduct(
            productTemplate("Recent Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        elasticsearchTestHelper.indexProducts(listOf(oldProduct, middleProduct, recentProduct))

        // Test filtering for all products (wide date range)
        val allProductsRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            startDateTime = initialTimeMillis - 1000, // slightly before first product
                            endDateTime = recentTimeMillis + 1000, // slightly after last product
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allProductsRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Old Product",
                "Middle Product",
                "Recent Product",
            )
        }

        // Test filtering for only middle and recent products
        val midRecentRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            startDateTime = middleTimeMillis - 1000, // slightly before middle product
                            endDateTime = recentTimeMillis + 1000, // slightly after last product
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(midRecentRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Middle Product",
                "Recent Product",
            )
        }

        val oldProductRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            startDateTime = initialTimeMillis - 1000, // slightly before first product
                            endDateTime = initialTimeMillis + 1000, // slightly after first product
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(oldProductRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Old Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles date filtering with LESS_THAN_OR_EQUAL_TO comparator correctly`() {
        val initialTimeMillis = clock.currentTimeMillis()

        // Create a product at initial time
        val oldProduct = brandUser.createProduct(
            productTemplate("Old Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        clock.advance(7, TimeUnit.DAYS)
        val middleTimeMillis = clock.currentTimeMillis()

        // Create a product at middle time
        val middleProduct = brandUser.createProduct(
            productTemplate("Middle Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        clock.advance(7, TimeUnit.DAYS)

        // Create a product at recent time
        val recentProduct = brandUser.createProduct(
            productTemplate("Recent Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        elasticsearchTestHelper.indexProducts(listOf(oldProduct, middleProduct, recentProduct))

        val beforeMiddleRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            endDateTime = middleTimeMillis + 1000, // slightly after middle product
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(beforeMiddleRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Old Product",
                "Middle Product",
            )
        }

        val beforeInitialRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            endDateTime = initialTimeMillis + 1000, // slightly after first product
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(beforeInitialRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Old Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles FIRST_SHIP_DATE filter with BETWEEN comparator correctly`() {
        val now = clock.currentDateTime()

        val earlyShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Early Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(30),
            ),
        ).product!!

        val midShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Mid Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(60),
            ),
        ).product!!

        val lateShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Late Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(90),
            ),
        ).product!!

        val noShipDateProduct = brandUser.createProduct(
            productTemplate(
                name = "No Ship Date Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
            ),
        ).product!!

        elasticsearchTestHelper.indexProducts(
            listOf(earlyShipProduct, midShipProduct, lateShipProduct, noShipDateProduct),
        )

        val earlyToMidRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            startDateTime = now.plusDays(20).millis,
                            endDateTime = now.plusDays(65).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(earlyToMidRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Early Ship Product",
                "Mid Ship Product",
            )
        }

        val lateShipRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            startDateTime = now.plusDays(70).millis,
                            endDateTime = now.plusDays(100).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(lateShipRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Late Ship Product")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles FIRST_SHIP_DATE filter with LESS_THAN_OR_EQUAL_TO comparator correctly`() {
        val now = clock.currentDateTime()

        val earlyShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Early Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(30),
            ),
        ).product!!

        val midShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Mid Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(60),
            ),
        ).product!!

        val lateShipProduct = brandUser.createProduct(
            productTemplate(
                name = "Late Ship Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(90),
            ),
        ).product!!

        val noShipDateProduct = brandUser.createProduct(
            productTemplate(
                name = "No Ship Date Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
            ),
        ).product!!

        elasticsearchTestHelper.indexProducts(
            listOf(earlyShipProduct, midShipProduct, lateShipProduct, noShipDateProduct),
        )

        val beforeMidShipRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            endDateTime = now.plusDays(45).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(beforeMidShipRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Early Ship Product")
        }

        val beforeLateShipRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            endDateTime = now.plusDays(75).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(beforeLateShipRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Early Ship Product",
                "Mid Ship Product",
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles combined filters with FIRST_SHIP_DATE correctly`() {
        val now = clock.currentDateTime()

        val earlyShipApple = brandUser.createProduct(
            productTemplate(
                name = "Apple Early Ship",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(30),
            ),
        ).product!!

        val lateShipApple = brandUser.createProduct(
            productTemplate(
                name = "Apple Late Ship",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(90),
            ),
        ).product!!

        val earlyShipBanana = brandUser.createProduct(
            productTemplate(
                name = "Banana Early Ship",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(30),
            ),
        ).product!!

        val lateShipBanana = brandUser.createProduct(
            productTemplate(
                name = "Banana Late Ship",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                expectedShipDate = now.plusDays(90),
            ),
        ).product!!

        elasticsearchTestHelper.indexProducts(
            listOf(earlyShipApple, lateShipApple, earlyShipBanana, lateShipBanana),
        )

        val earlyAppleRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "Apple",
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.LESS_THAN_OR_EQUAL_TO,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            endDateTime = now.plusDays(60).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(earlyAppleRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Apple Early Ship")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader returns products with both Cookie and Cookies in the name when searching for Cookie`() {
        // Create test products with different variations of "Cookie" in the name
        val cookieProduct = brandUser.createProduct(
            productTemplate("Dog Cookie Treats", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val cookiesProduct = brandUser.createProduct(
            productTemplate("Dog Cookies Treats", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val mixedCaseProduct = brandUser.createProduct(
            productTemplate("Fancy Cookies Biscuits", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(cookieProduct, cookiesProduct, mixedCaseProduct))

        // Test text search for "Cookie"
        val cookieSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Cookie",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(cookieSearchRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Dog Cookie Treats",
                "Dog Cookies Treats",
                "Fancy Cookies Biscuits",
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles case insensitive search correctly`() {
        // Create test products with mixed case names
        val upperCaseProduct = brandUser.createProduct(
            productTemplate("UPPERCASE JACKET", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val titleCaseProduct = brandUser.createProduct(
            productTemplate("Title Case Jacket", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val lowerCaseProduct = brandUser.createProduct(
            productTemplate("lowercase jacket", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(upperCaseProduct, titleCaseProduct, lowerCaseProduct))

        // Search using lowercase
        val lowercaseSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "jacket",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(lowercaseSearchRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "UPPERCASE JACKET",
                "Title Case Jacket",
                "lowercase jacket",
            )
        }

        // Search using uppercase
        val uppercaseSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "JACKET",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(uppercaseSearchRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "UPPERCASE JACKET",
                "Title Case Jacket",
                "lowercase jacket",
            )
        }

        // Search using mixed case
        val mixedCaseSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "JaCkEt",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(mixedCaseSearchRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "UPPERCASE JACKET",
                "Title Case Jacket",
                "lowercase jacket",
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader correctly finds products by option SKU query`() {
        // Create test products with different SKUs
        val productWithSku1 = brandUser.createProduct(
            productTemplate(
                name = "Regular Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                optionSku = "SKU123ABC",
            ),
        ).product!!

        val productWithSku2 = brandUser.createProduct(
            productTemplate(
                name = "Another Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                optionSku = "SKU456DEF",
            ),
        ).product!!

        val productWithNoSku = brandUser.createProduct(
            productTemplate(
                name = "Missing Product",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
            ),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(productWithSku1, productWithSku2, productWithNoSku))

        // Test search by exact SKU
        val exactSkuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "SKU123ABC",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(exactSkuRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Regular Product")
        }

        // Test search by partial SKU
        val partialSkuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "123",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(partialSkuRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().name).isEqualTo("Regular Product")
        }

        // Test search by common partial SKU pattern
        val commonPatternRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "SKU",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(commonPatternRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Regular Product",
                "Another Product",
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader correctly finds products by option SKU query with case insensitivity`() {
        // Create test products with different SKUs
        val productWithSkuUpper = brandUser.createProduct(
            productTemplate(
                name = "Product with Uppercase SKU",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                optionSku = "SKU123ABC",
            ),
        ).product!!

        val productWithSkuLower = brandUser.createProduct(
            productTemplate(
                name = "Product with Lowercase SKU",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                optionSku = "sku456def",
            ),
        ).product!!

        val productWithSkuMixed = brandUser.createProduct(
            productTemplate(
                name = "Product with Mixed-case SKU",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                optionSku = "SkU789XyZ",
            ),
        ).product!!

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(productWithSkuUpper, productWithSkuLower, productWithSkuMixed))

        // Test search by lowercase sku
        val lowercaseSkuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "sku",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(lowercaseSkuRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Product with Uppercase SKU",
                "Product with Lowercase SKU",
                "Product with Mixed-case SKU",
            )
        }

        // Test search by uppercase SKU
        val uppercaseSkuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "SKU",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(uppercaseSkuRequest)) {
            assertThat(products).hasSize(3)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Product with Uppercase SKU",
                "Product with Lowercase SKU",
                "Product with Mixed-case SKU",
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader correctly finds products by option name query`() {
        val productWithLavenderOption = brandUser.createProduct(
            productTemplateWithVariation(
                name = "Generic Candle",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                variationName = "Scent",
                variationValue = "Lavender",
            ),
        ).product!!

        val productWithVanillaOption = brandUser.createProduct(
            productTemplateWithVariation(
                name = "Generic Candle",
                lifecycleState = LifecycleState.PUBLISHED,
                brandToken = brand.token,
                variationName = "Scent",
                variationValue = "Vanilla",
            ),
        ).product!!

        elasticsearchTestHelper.indexProducts(listOf(productWithLavenderOption, productWithVanillaOption))

        val lavenderSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Lavender",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(lavenderSearchRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().options.first().name).isEqualTo("Lavender")
        }

        val vanillaSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Vanilla",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(vanillaSearchRequest)) {
            assertThat(products).hasSize(1)
            assertThat(products.first().options.first().name).isEqualTo("Vanilla")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader filters out deleted products from search results`() {
        // Create test products
        val activeProduct = brandUser.createProduct(
            productTemplate("Active Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val productToDelete = brandUser.createProduct(
            productTemplate("Product To Delete", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val draftProduct = brandUser.createProduct(
            productTemplate("Draft Product", LifecycleState.DRAFT, brand.token),
        ).product!!

        // Index the products in Elasticsearch first
        elasticsearchTestHelper.indexProducts(listOf(activeProduct, productToDelete, draftProduct))

        // Then delete one product
        brandUser.deleteProduct(productToDelete.token!!)

        // Test basic search - should only return non-deleted products
        val searchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(searchRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Active Product",
                "Draft Product",
            )
            // Verify that the deleted product is not in the results
            assertThat(products.map { it.name }).doesNotContain("Product To Delete")
        }

        // Test with text search - should also filter out deleted products
        val textSearchRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Product",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(textSearchRequest)) {
            assertThat(products).hasSize(2)
            assertThat(products.map { it.name }).containsExactlyInAnyOrder(
                "Active Product",
                "Draft Product",
            )
            // Verify that the deleted product is not in the results
            assertThat(products.map { it.name }).doesNotContain("Product To Delete")
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles web bridge import job token filter correctly`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()

        // Create web bridge import job
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )

        // Create products
        val webBridgeProduct = brandUser.createProduct(
            productTemplate("Web Bridge Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val regularProduct = brandUser.createProduct(
            productTemplate("Regular Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Create web bridge import job item linking the product to the job
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeProduct.token!!.toToken(),
            sourceItemId = "source-item-123",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Index the products in Elasticsearch
        elasticsearchTestHelper.indexProducts(listOf(webBridgeProduct, regularProduct))

        // Test filtering by web bridge import job token
        val webBridgeRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken.id,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(webBridgeRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(webBridgeProduct.token)
            assertThat(products.first().name).isEqualTo("Web Bridge Product")
        }

        // Test that request without filter returns both products
        val allProductsRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allProductsRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                webBridgeProduct.token,
                regularProduct.token,
            )
        }
    }

    @Test
    @RunJobs
    fun `indexed data loader handles web bridge import job token filter with other filters correctly`() {
        val webBridgeImportJobToken = Token.generate<WEB_BRIDGE_IMPORT_JOB>()

        // Create web bridge import job
        serviceEventFixture.createWebBridgeImportJob(
            token = webBridgeImportJobToken,
            brandToken = brand.token,
            status = WebBridgeImportJob.Status.COMPLETED,
            lastBatchCompletedAt = null,
        )

        // Create products with web bridge import job token
        val webBridgeJewelryProduct = brandUser.createProduct(
            productTemplate("Web Bridge Jewelry Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        val webBridgeApparelProduct = brandUser.createProduct(
            productTemplate("Web Bridge Apparel Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Create regular product
        val regularJewelryProduct = brandUser.createProduct(
            productTemplate("Regular Jewelry Product", LifecycleState.PUBLISHED, brand.token),
        ).product!!

        // Create web bridge import job items
        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeJewelryProduct.token!!.toToken(),
            sourceItemId = "source-jewelry-123",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        serviceEventFixture.createWebBridgeImportJobItem(
            token = Token.generate(),
            importJobToken = webBridgeImportJobToken,
            productToken = webBridgeApparelProduct.token!!.toToken(),
            sourceItemId = "source-apparel-456",
            status = WebBridgeImportJob.Status.COMPLETED,
        )

        // Index all products in Elasticsearch
        elasticsearchTestHelper.indexProducts(
            listOf(
                webBridgeJewelryProduct,
                webBridgeApparelProduct,
                regularJewelryProduct,
            ),
        )

        // Test filtering by web bridge import job token and text search
        val jewelryWebBridgeRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken.id,
                query = "Jewelry",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(jewelryWebBridgeRequest)) {
            assertThat(products).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.first().token).isEqualTo(webBridgeJewelryProduct.token)
            assertThat(products.first().name).isEqualTo("Web Bridge Jewelry Product")
        }

        // Test that text search without web bridge filter returns both jewelry products
        val allJewelryRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                query = "Jewelry",
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allJewelryRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                webBridgeJewelryProduct.token,
                regularJewelryProduct.token,
            )
        }

        // Test that web bridge filter without text search returns both web bridge products
        val allWebBridgeRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            brandToken = brand.token.id,
            productFilters = BrandProductsFilterRequest(
                webBridgeImportJobToken = webBridgeImportJobToken.id,
            ),
        )

        with(brandUser.action<GetBrandProductsAction>().getBrandProducts(allWebBridgeRequest)) {
            assertThat(products).hasSize(2)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                webBridgeJewelryProduct.token,
                webBridgeApparelProduct.token,
            )
        }
    }

    private fun productTemplate(
        name: String,
        lifecycleState: LifecycleState,
        brandToken: Token<TokenType.BRAND>,
        expectedShipDate: DateTime? = null,
        optionSku: String? = null,
    ): Product {
        return Product(
            brandToken = brandToken.id,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            taxonomyType = taxonomyType,
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(),
                    wholesalePriceCents = 1000L,
                    retailPriceCents = 2000L,
                    brandCode = optionSku,
                ).runIfNotNull(expectedShipDate) { shipDate ->
                    copy(
                        expectedShipDate = shipDate.millis,
                        orderabilityType = OrderabilityType.PREORDER,
                    )
                },
            ),
        ).runIfNotNull(expectedShipDate) { shipDate ->
            copy(
                preorderable = true,
                expectedShipDate = shipDate.millis,
            )
        }
    }

    private fun productTemplateWithVariation(
        name: String,
        lifecycleState: LifecycleState,
        brandToken: Token<TokenType.BRAND>,
        variationName: String,
        variationValue: String,
    ): Product {
        return Product(
            brandToken = brandToken.id,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = variationName,
                        values = listOf(variationValue),
                    ),
                ),
            ),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            taxonomyType = taxonomyType,
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(ProductVariation(name = variationName, value_ = variationValue)),
                    wholesalePriceCents = 1000L,
                    retailPriceCents = 2000L,
                ),
            ),
        )
    }
}
