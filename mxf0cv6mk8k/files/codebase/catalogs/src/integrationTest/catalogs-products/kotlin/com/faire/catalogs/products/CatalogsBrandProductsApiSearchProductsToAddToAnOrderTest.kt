package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest.SelectabilityFilter
import com.faire.catalogs.proto.InternalSearchEligibleProductsResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/*
 * This mirrors the BrandProductsApiSearchProductsToAddToAnOrderTest in backend.
 * Because we left the brand order specific functionality in the backend, this class calls and tests the internal
 * catalogsRPCServiceClient.SearchEligibleProducts() method. I kept the same test name to make it easier to match the
 * test classes. It's also the name of the FE API endpoint.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsBrandProductsApiSearchProductsToAddToAnOrderTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var brandRetailerAndAdminTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        val scenario = testScenarioRunner.setup(brandRetailerAndAdminTestScenarioFactory)

        brand = scenario.brand
        brandUser = scenario.brandUserTester
        adminUser = scenario.adminUserTester
        retailerUser = scenario.retailerUserTester
    }

    @Test
    @RunJobs
    fun `can filter by preorderability and shipping window`() {
        val p1WithExpectedShipWindowDays2 = productBuilderProvider.get()
            .setName("Plant Fruit")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p2WithExpectedShipWindowDays2 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val pWithExpectedShipDate2DaysAfter = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(2))
            .build(brand)

        val pExpectedShipWindowDays4 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipWindowDays = 4)
            .build(brand)

        val plantPot = productBuilderProvider.get().setName("Plant Pot").build(brand)
        val plantSeed = productBuilderProvider.get().setName("Plant Seed").build(brand)

        elasticsearchTestHelper.indexProducts(
            listOf(
                p1WithExpectedShipWindowDays2,
                p2WithExpectedShipWindowDays2,
                pWithExpectedShipDate2DaysAfter,
                pExpectedShipWindowDays4,
                plantPot,
                plantSeed,
            ),
        )

        val responseWithBothPreorderableAndNotPreorderable = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
        )
        assertThat(responseWithBothPreorderableAndNotPreorderable.products).hasSize(6)

        val responseWithOnlyPreorderableProducts = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
        )
        assertSelectabilityAndOrderingOfResults(
            responseWithOnlyPreorderableProducts,
            trues = listOf(
                p1WithExpectedShipWindowDays2,
                p2WithExpectedShipWindowDays2,
                pWithExpectedShipDate2DaysAfter,
                pExpectedShipWindowDays4,
            ),
            falses = listOf(plantPot, plantSeed),
        )

        val responseWithPreorderableFilteredByShippingWindow = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = p1WithExpectedShipWindowDays2.getExpectedShippingWindow(),
        )
        assertSelectabilityAndOrderingOfResults(
            responseWithPreorderableFilteredByShippingWindow,
            trues = listOf(p1WithExpectedShipWindowDays2, p2WithExpectedShipWindowDays2),
            falses = listOf(pWithExpectedShipDate2DaysAfter, pExpectedShipWindowDays4, plantPot, plantSeed),
        )

        val responseWithPreorderableFilteredByShippingWindowThatStartsLater = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = pWithExpectedShipDate2DaysAfter.getExpectedShippingWindow(),
        )
        assertSelectabilityAndOrderingOfResults(
            responseWithPreorderableFilteredByShippingWindowThatStartsLater,
            trues = listOf(pWithExpectedShipDate2DaysAfter),
            falses = listOf(
                p1WithExpectedShipWindowDays2,
                p2WithExpectedShipWindowDays2,
                pExpectedShipWindowDays4,
                plantPot,
                plantSeed,
            ),
        )

        val responseWithNotPreorderable = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.EXCEPT,
        )

        assertSelectabilityAndOrderingOfResults(
            responseWithNotPreorderable,
            trues = listOf(plantSeed, plantPot),
            falses = listOf(
                pWithExpectedShipDate2DaysAfter,
                p2WithExpectedShipWindowDays2,
                pExpectedShipWindowDays4,
                p1WithExpectedShipWindowDays2,
            ),
        )
    }

    @Test
    @RunJobs
    fun `pagination works correctly, no items missed or repeated`() {
        val expectedShipDate = clock.currentDateTime().plusDays(30)
        val p1 = productBuilderProvider.get()
            .setName("Plant A")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p2 = productBuilderProvider.get()
            .setName("Plant B")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p3 = productBuilderProvider.get()
            .setName("Plant C")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p4 = productBuilderProvider.get()
            .setName("Plant D")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p5 = productBuilderProvider.get()
            .setName("Plant E")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p6 = productBuilderProvider.get()
            .setName("Plant F")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)
        clock.advance(1, TimeUnit.DAYS)

        val p7 = productBuilderProvider.get()
            .setName("Plant G")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)
        val p8 = productBuilderProvider.get()
            .setName("Plant H")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, TimeUnit.DAYS)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3, p4, p5, p6, p7, p8))

        // p1, p3, p5, p7 are selectable and appear on first two pages
        val response1 = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            pageNumber = 1,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response1, trues = listOf(p7, p5))

        val response2 = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            pageNumber = 2,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response2, trues = listOf(p3, p1))

        // p2, p4, p6, p8 are not selectable and appear on last two pages
        val response3 = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            pageNumber = 3,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response3, falses = listOf(p8, p6))

        val response4 = internalSearchEligibleProducts(
            brandToken = brand.token,
            query = "plant",
            preorderFilter = SearchEligibleProductsRequest.PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            pageNumber = 4,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response4, falses = listOf(p4, p2))
    }

    private fun assertSelectabilityAndOrderingOfResults(
        response: InternalSearchEligibleProductsResponse,
        trues: List<Product> = listOf(),
        falses: List<Product> = listOf(),
    ) {
        assertThat(
            response.products.associate { product ->
                product.productToken to product.isSelectable()
            },
        ).isEqualTo(trues.associate { it.token to true } + falses.associate { it.token to false })

        // selectable items should be ranked before unselectable items
        assertThat(response.products.take(trues.size)).allMatch { it.isSelectable() }
        assertThat(response.products.takeLast(falses.size)).allMatch { !it.isSelectable() }
    }

    private fun SearchEligibleProductsResponse.ProductDetail.isSelectable(): Boolean {
        return optionDetails.mapNotNullToSet { it.isSelectable }.single()
    }

    private fun internalSearchEligibleProducts(
        brandToken: Token<BRAND>,
        query: String,
        preorderFilter: SearchEligibleProductsRequest.PreorderFilter = SearchEligibleProductsRequest.PreorderFilter.ALL,
        shippingWindowFilter: ShippingWindow? = null,
        pageNumber: Long = 1,
        pageSize: Long = 10,
    ): InternalSearchEligibleProductsResponse {
        val request = InternalSearchEligibleProductsRequest(
            brandToken = brandToken.id,
            pageNumber = pageNumber,
            pageSize = pageSize,
            query = query,
            selectabilityFilter = SelectabilityFilter(
                preorderFilter = preorderFilter,
                shippingWindow = shippingWindowFilter?.toProto(),
                excludeNotForSaleProducts = false,
            ),
        )
        return catalogsRPCServiceClient.SearchEligibleProducts().executeBlocking(request)
    }
}
