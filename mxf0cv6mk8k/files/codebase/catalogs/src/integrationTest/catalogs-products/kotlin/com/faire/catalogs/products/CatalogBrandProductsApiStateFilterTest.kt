package com.faire.catalogs.products
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.products.createAdminDelistedProduct
import com.faire.products.updateAdminDelistedProduct
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogBrandProductsApiStateFilterTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var helperFactory: CatalogBrandProductsApiTestHelper.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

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
    fun `filter by state`() {
        // DRAFT
        val draftProducts = (1..3).map { helper.createDraftProduct(index = it) }

        // PUBLISHED
        val activeProducts = (1..2).map { helper.createActiveProduct(index = it) }
        val outOfStockProducts = (1..4).map { helper.createOutOfStockProduct() }
        val backorderedProducts = (1..5).map { helper.createBackorderedProduct() }

        // UNPUBLISHED
        val inactiveProduct = helper.createInactiveProduct()

        // SOFT-DELETED
        val softDeletedProduct = productBuilderProvider.get()
            .setName("SoftDeleted")
            .setLifecycleState(SOFT_DELETED)
            .build(brand)

        softDeletedProduct.assertLifecycleState(SOFT_DELETED)

        // null state, select all products except soft-deleted product
        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(paginationData!!.totalResults).isEqualTo(15)
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                (draftProducts + activeProducts + outOfStockProducts + backorderedProducts + inactiveProduct).map { it.token },
            )
            assertThat(nextRequest).isNull()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 3,
                active = 2,
                inactive = 1,
                outOfStock = 4,
                backordered = 5,
            )
        }

        // STATE_CATEGORY_UNKNOWN state, select all products except soft-deleted product
        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.STATE_CATEGORY_UNKNOWN,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(paginationData!!.totalResults).isEqualTo(15)
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                (draftProducts + activeProducts + outOfStockProducts + backorderedProducts + inactiveProduct).map { it.token },
            )
            assertThat(nextRequest).isNull()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 3,
                active = 2,
                inactive = 1,
                outOfStock = 4,
                backordered = 5,
            )
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(paginationData!!.totalResults).isEqualTo(11)
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                (activeProducts + outOfStockProducts + backorderedProducts).map { it.token },
            )
            assertThat(nextRequest).isNull()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 3,
                active = 2,
                inactive = 1,
                outOfStock = 4,
                backordered = 5,
            )
        }

        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.UNPUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single().token).isEqualTo(inactiveProduct.token)
            assertThat(nextRequest).isNull()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 3,
                active = 2,
                inactive = 1,
                outOfStock = 4,
                backordered = 5,
            )
        }

        val request5 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.DRAFT,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request5)) {
            assertThat(paginationData!!.totalResults).isEqualTo(3)
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts.map { it.token })
            assertThat(nextRequest).isNull()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 3,
                active = 2,
                inactive = 1,
                outOfStock = 4,
                backordered = 5,
            )
        }

        for (request in listOf(request1, request2, request3, request4, request5)) {
            val requestProductFilters = request.productFilters!!
            val disabledBulkEditorV2Request = request.copy(
                productFilters = requestProductFilters.copy(
                    bulkEditorV2Enabled = null,
                ),
            )
            with(brandUser.getBrandProducts(disabledBulkEditorV2Request)) {
                assertThat(products).hasSize(
                    when (request) {
                        request1, request2 -> 15
                        request3 -> 11
                        request4 -> 1
                        request5 -> 3
                        else -> 0
                    },
                )
                assertThat(totalResultsByState).assertTotalResultsCounts(
                    draft = 3,
                    active = 2,
                    inactive = 1,
                    outOfStock = 4,
                    backordered = 5,
                )
            }
        }
    }

    @Test
    @RunJobs
    fun `filter by state ignores admin delisted products for all states`() {
        val activeProducts = (1..2).map { helper.createActiveProduct(index = it) }
        val inactiveProduct = helper.createInactiveProduct()

        var request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 2,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }
        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = activeProducts[0].token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "test",
        )

        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactly(
                activeProducts[1].token,
            )
            assertThat(paginationData?.totalResults).isEqualTo(1)
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }
        // Make sure that tab counts stay consistent across all state queries
        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.UNPUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }
        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = inactiveProduct.token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "test",
        )

        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    @RunJobs
    fun `filter by state ignores counterfeit products for all states`() {
        val activeProductToken = helper.createActiveProduct(index = 1).token!!
        helper.createInactiveProduct()
        helper.createDraftProduct(index = 1)
        val newProduct = productBuilderProvider.get().setName("Bad word").setLifecycleState(UNPUBLISHED).build(brand)
        serviceEventFixture.createInternalProductReview(
            productToken = newProduct.token!!.toToken(),
            state = InternalProductReview.State.DENIED_SAFETY,
            resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN,
        )

        var request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactly(
                activeProductToken,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 1,
                active = 1,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }

        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.UNPUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 1,
                active = 1,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    @RunJobs
    fun `filter by state includes relisted products`() {
        val activeProducts = (1..2).map { helper.createActiveProduct(index = it) }

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = activeProducts[0].token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "test",
        )

        var request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.updateAdminDelistedProduct(
            productToken = activeProducts[0].token!!.toToken(),
            delistedAt = clock.currentDateTime(),
        ) { ev ->
            ev.copy(
                relistedAt = clock.currentDateTime(),
                relistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
                relistComment = "Relisting",
            )
        }

        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                activeProducts[0].token,
                activeProducts[1].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 2,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    fun `applying brand product filters or search query without a state filter will not include soft-deleted products`() {
        val activeProductToken = helper.createActiveProduct(index = 0).token
        val softDeletedProduct = productBuilderProvider.get()
            .setName("SoftDeleted")
            .setLifecycleState(SOFT_DELETED)
            .build(brand)

        softDeletedProduct.assertLifecycleState(SOFT_DELETED)

        val brandProductFilters = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "e",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.getBrandProducts(brandProductFilters)) {
            assertThat(products.single().token).isEqualTo(activeProductToken)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "e",
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.single().token).isEqualTo(activeProductToken)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }

        // tests below show that BrandProductsFilterRequest.query returns the same results as before our feature
        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "e",
            ),
        )

        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.single().token).isEqualTo(activeProductToken)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }
    }

    @Test
    fun `delisted products are filtered out of the state counts on brand product search`() {
        val productsList = (1..3).map {
            helper.createActiveProduct(index = it)
        }
        val totalProductsCount = productsList.size
        val totalProductsCountLong = totalProductsCount.toLong()

        // all products should be returned when no product has been delisted
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(
                        state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                    ),
                ),
            ),
        ) {
            assertThat(products).hasSize(totalProductsCount)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = totalProductsCountLong)
        }

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = productsList[0].token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Delisted",
        )

        // product should be filtered out
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(
                        state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                    ),
                ),
            ),
        ) {
            assertThat(products).hasSize(totalProductsCount - 1)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = totalProductsCountLong - 1)
            assertThat(products.map { it.token }).doesNotContain(productsList[0].token)
        }

        // product should be filtered out of count even if the search state doesn't match
        // the tab we are checking (FD-168635)
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(
                        state = BrandProductsFilterRequest.StateCategory.UNPUBLISHED,
                    ),
                ),
            ),
        ) {
            assertThat(totalResultsByState).assertTotalResultsCounts(active = totalProductsCountLong - 1)
        }
    }

    @Test
    @RunJobs
    fun `paginate properly when filtering admin delisted products`() {
        val activeProducts = (1..5).map { helper.createActiveProduct(index = it) }
        var request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
            paginationData = RequestPaginationData(pageSize = 2),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(paginationData?.totalResults).isEqualTo(5)
            assertThat(paginationData?.pageCount).isEqualTo(3)
            assertThat(products.map { it.token }).containsExactly(
                activeProducts[0].token,
                activeProducts[1].token,
            )
        }

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = activeProducts[0].token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserTester.basicUser.token!!.toToken(),
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "test",
        )

        request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                bulkEditorV2Enabled = true,
            ),
            paginationData = RequestPaginationData(pageSize = 2),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(paginationData?.totalResults).isEqualTo(4)
            assertThat(paginationData?.pageCount).isEqualTo(2)
            assertThat(products.map { it.token }).containsExactly(
                activeProducts[1].token,
                activeProducts[2].token,
            )
        }
    }
}
