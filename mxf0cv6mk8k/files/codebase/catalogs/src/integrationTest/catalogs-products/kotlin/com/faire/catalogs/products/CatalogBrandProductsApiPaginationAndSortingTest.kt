package com.faire.catalogs.products
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsRequest.SortBy.A_TO_Z
import com.faire.proto.product.GetBrandProductsRequest.SortBy.Z_TO_A
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogBrandProductsApiPaginationAndSortingTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var helperFactory: CatalogBrandProductsApiTestHelper.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var adminUserTester: AdminUserTester

    private lateinit var helper: CatalogBrandProductsApiTestHelper

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester

        categoryTestUtils.createTaxonomiesForTest()

        helper = helperFactory.create(brand, brandUser)
    }

    @Test
    fun `pagination works`() {
        (1..8).map { helper.createDraftProduct(index = it) }

        val expectedRequest1 = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 2, pageSize = 3),
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )

        // default pageNumber to 1
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageSize = 3),
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ),
        ) {
            assertThat(products).hasSize(3)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(3)
            assertThat(pagination.pageCount).isEqualTo(3)
            assertThat(pagination.totalResults).isEqualTo(8)

            assertThat(nextRequest).isEqualTo(expectedRequest1)
        }

        val expectedRequest2 = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 3, pageSize = 3),
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )

        with(brandUser.getBrandProducts(expectedRequest1)) {
            assertThat(products).hasSize(3)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(2)
            assertThat(pagination.pageSize).isEqualTo(3)
            assertThat(pagination.pageCount).isEqualTo(3)
            assertThat(pagination.totalResults).isEqualTo(8)

            assertThat(nextRequest).isEqualTo(expectedRequest2)
        }

        with(brandUser.getBrandProducts(expectedRequest2)) {
            assertThat(products).hasSize(2)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(3)
            assertThat(pagination.pageSize).isEqualTo(3)
            assertThat(pagination.pageCount).isEqualTo(3)
            assertThat(pagination.totalResults).isEqualTo(8)

            assertThat(nextRequest).isNull()
        }

        // default pageSize to 20
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ),
        ) {
            assertThat(products).hasSize(8)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(20)
            assertThat(pagination.pageCount).isEqualTo(1)
            assertThat(pagination.totalResults).isEqualTo(8)

            assertThat(nextRequest).isNull()
        }
    }

    @Test
    fun `sortBy works`() {
        val draftProductToken = helper.createDraftProduct(index = 1).token
        val activeProductToken = helper.createActiveProduct(index = 1).token
        val outOfStockProductToken = helper.createOutOfStockProduct().token
        val backorderedProductToken = helper.createBackorderedProduct().token
        val inactiveProductToken = helper.createInactiveProduct().token

        // default is SortBy.A_TO_Z on product name
        assertThat(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    sortBy = null,
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ).products.map { it.token },
        ).containsExactly(
            activeProductToken,
            backorderedProductToken,
            draftProductToken,
            inactiveProductToken,
            outOfStockProductToken,
        )

        assertThat(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    sortBy = Z_TO_A,
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ).products.map { it.token },
        ).containsExactly(
            outOfStockProductToken,
            inactiveProductToken,
            draftProductToken,
            backorderedProductToken,
            activeProductToken,
        )
    }

    @Test
    fun `when sorting, with two products with same sort falls back to created ordering`() {
        // Create a large number of products to ensure that the test fails due to the indeterministic sort order
        // if sorted by name only
        val activeProductCount = 5
        val activeProducts = List(activeProductCount) {
            // use seconds due to mysql timestamps
            clock.advance(10, TimeUnit.SECONDS)

            helper.createActiveProduct(index = 0) // use same index to match names
        }

        // null state, select all products except soft-deleted product
        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
            sortBy = A_TO_Z,
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(paginationData!!.totalResults).isEqualTo(activeProductCount.toLong())
            assertThat(products.map { it.token }).containsExactlyElementsOf(activeProducts.map { it.token!! })
            assertThat(nextRequest).isNull()
        }
    }

    @Test
    fun `paginated requests return all results when sorted by name that's non-unique`() {
        val totalDraftProductCount = 5
        val draftProductIndex = 1
        val pageSize = 1L

        val draftProductTokens = (1..totalDraftProductCount).map {
            // add time to assert values are different
            clock.advance(10, TimeUnit.SECONDS)
            // use same index to create same name for all products
            helper.createDraftProduct(index = draftProductIndex).token
        }

        val allProductTokens = (1..ceil(totalDraftProductCount / pageSize.toDouble()).toLong()).flatMap { pageNumber ->
            with(
                brandUser.getBrandProducts(
                    GetBrandProductsRequest(
                        paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize),
                        productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                        sortBy = GetBrandProductsRequest.SortBy.A_TO_Z,
                    ),
                ),
            ) {
                assertThat(totalResultsByState).assertTotalResultsCounts(draft = totalDraftProductCount.toLong())
                products.map { it.token }
            }
        }

        assertThat(allProductTokens).containsExactlyElementsOf(draftProductTokens)
    }

    @Test
    fun `fetch from correct brand`() {
        val brand2 = brandBuilderProvider.get().build()
        productBuilderProvider.get().build(brand2)

        val productToken = helper.createActiveProduct(index = 1).token

        assertThat(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ).products.single().token,
        ).isEqualTo(productToken)
    }
}
