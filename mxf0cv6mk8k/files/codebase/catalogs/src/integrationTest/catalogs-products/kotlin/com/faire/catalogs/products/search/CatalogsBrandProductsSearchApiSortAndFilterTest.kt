package com.faire.catalogs.products.search

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getBrandProducts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.assertLifecycleState
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsSearchApiSortAndFilterTest : CatalogsBrandProductsSearchTestBase() {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `test filtering`() {
        val testProducts = makeTestProducts(BRAND_PORTAL_SINGLE_PRODUCT)

        // unknown values are treated as null filters
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(
                        state = StateCategory.STATE_CATEGORY_UNKNOWN,
                        productTypeFilters = listOf(BrandProductsFilterRequest.ProductType.PRODUCT_TYPE_UNKNOWN),
                    ),
                ),
            ),
        ) {
            assertThat(products).hasSize(5)
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.DRAFT),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single()).isEqualTo(testProducts.draft)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.ACTIVE),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single()).isEqualTo(testProducts.active)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.INACTIVE),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single()).isEqualTo(testProducts.inactive)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.OUT_OF_STOCK),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single()).isEqualTo(testProducts.outOfStock)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.BACKORDERED),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.single()).isEqualTo(testProducts.backordered)
            assertOneOfEachResultCount(totalResultsByState)
        }
    }

    @Test
    fun `search correctly filters by published and unpublished`() {
        val active = brandUser.createProduct(
            productTemplate("Active", PUBLISHED, brand.token),
        ).product!!
        active.assertLifecycleState(PUBLISHED)
        clock.advance(1, TimeUnit.MINUTES)

        val publishedButInactive = brandUser.createProduct(
            productTemplate("Active", PUBLISHED, brand.token).copy(
                state = Product.State.SALES_PAUSED,
                options = listOf(
                    ProductOption(
                        lifecycleState = PUBLISHED,
                        variations = listOf(),
                        wholesalePriceCents = 100L,
                        retailPriceCents = 200L,
                        availableUnits = 0,
                    ),
                ),
            ),
        ).product!!
        publishedButInactive.assertLifecycleState(PUBLISHED, isSalesPaused = true)
        assertThat(publishedButInactive.brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
        clock.advance(1, TimeUnit.MINUTES)

        val inactive = brandUser.createProduct(
            productTemplate("Inactive", UNPUBLISHED, brand.token),
        ).product!!
        inactive.assertLifecycleState(UNPUBLISHED)
        clock.advance(1, TimeUnit.MINUTES)

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.INACTIVE),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.map { it.token }).contains(inactive.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 1,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.ACTIVE),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.map { it.token }).contains(active.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 1,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.PUBLISHED),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(products.map { it.token }).contains(active.token)
            assertThat(products.map { it.token }).contains(publishedButInactive.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 1,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(state = StateCategory.UNPUBLISHED),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.map { it.token }).contains(inactive.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 1,
                outOfStock = 1,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(
                        state = StateCategory.PUBLISHED,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertThat(products.map { it.token }).contains(publishedButInactive.token)
            // total results by state adjusted by brandAvailability
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 1,
                backordered = 0,
            )
        }
    }

    @Test
    fun `search can filter products by product type filter`() {
        with(brandUser.getBrandProducts()) {
            assertThat(products).isEmpty()
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().setLifecycleState(DRAFT).build(brand)
        with(brandUser.getBrandProducts()) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(product1.token, product2.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 1,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        val preorderableProduct = productBuilderProvider.get()
            .makePreorderable()
            .setOrderByDate(clock.currentDateTime().plusDays(5).millis)
            .build(brand)
        productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1)
            .setLifecycleState(SOFT_DELETED)
            .build(brand)
        with(brandUser.getBrandProducts()) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrder(product1.token, product2.token, preorderableProduct.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 1,
                active = 2,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        val getPreOrderProductRequestUsingProductFilters = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            productFilters = BrandProductsFilterRequest(
                productTypeFilters = listOf(BrandProductsFilterRequest.ProductType.PREORDER),
            ),
        )
        with(brandUser.getBrandProducts(getPreOrderProductRequestUsingProductFilters)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(preorderableProduct.token)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    fun `test sort orders`() {
        val testProducts = makeTestProducts(BRAND_PORTAL_SINGLE_PRODUCT)

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = null, // default is SortBy.A_TO_Z
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products).containsExactly(
                testProducts.active,
                testProducts.backordered,
                testProducts.draft,
                testProducts.inactive,
                testProducts.outOfStock,
            )
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.A_TO_Z,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products).containsExactly(
                testProducts.active,
                testProducts.backordered,
                testProducts.draft,
                testProducts.inactive,
                testProducts.outOfStock,
            )
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.Z_TO_A,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products).containsExactly(
                testProducts.outOfStock,
                testProducts.inactive,
                testProducts.draft,
                testProducts.backordered,
                testProducts.active,
            )
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.LAST_MODIFIED,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            // currently sorted by created order
            assertThat(products).containsExactly(
                testProducts.backordered,
                testProducts.outOfStock,
                testProducts.inactive,
                testProducts.active,
                testProducts.draft,
            )
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.PUBLISHED_FIRST,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            // TODO (Raf/Rob): currently sorted by created order, should be by first_published_at, then created_at
//      assertThat(products).containsExactly(
//          testProducts.active,
//          testProducts.outOfStock,  // technically published
//          testProducts.backordered, // technically published
//          testProducts.draft,
//          testProducts.inactive,
//      )
            assertThat(products).containsExactly(
                testProducts.backordered,
                testProducts.outOfStock,
                testProducts.inactive,
                testProducts.active,
                testProducts.draft,
            )
            assertOneOfEachResultCount(totalResultsByState)
        }
    }

    @Test
    fun `test orders sort by new score`() {
        val testProducts = makeTestProducts()
        val productTokenList =
            listOf(
                testProducts.active,
                testProducts.inactive,
                testProducts.backordered,
                testProducts.draft,
                testProducts.outOfStock,
            ).map { it.token!! }

        // set products' newScores
        for ((newScore, productToken) in productTokenList.withIndex()) {
            setProductNewScoreWithToken(productToken, newScore.toLong())
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.BEST_SCORE_LAST,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products.map { it.token }).isEqualTo(productTokenList)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.BEST_SCORE_FIRST,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products.map { it.token }).isEqualTo(productTokenList.reversed())
            assertOneOfEachResultCount(totalResultsByState)
        }
    }

    @Test
    fun `test orders with same new score sort by name`() {
        val testProducts = makeTestProducts()
        val productTokenWithNewScoreOneList =
            listOf(
                testProducts.active,
                testProducts.backordered,
            ).map { it.token!! }
        val productTokenWithNewScoreTwoList =
            listOf(
                testProducts.outOfStock,
                testProducts.inactive,
                testProducts.draft,
            ).map { it.token!! }

        // set products' newScores
        productTokenWithNewScoreOneList.onEach { productToken ->
            setProductNewScoreWithToken(productToken, 1)
        }
        productTokenWithNewScoreTwoList.onEach { productToken ->
            setProductNewScoreWithToken(productToken, 2)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.BEST_SCORE_FIRST,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products.map { it.token })
                .isEqualTo(productTokenWithNewScoreTwoList.reversed() + productTokenWithNewScoreOneList)
            assertOneOfEachResultCount(totalResultsByState)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    sortBy = SortBy.BEST_SCORE_LAST,
                ),
            ),
        ) {
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertThat(products.map { it.token })
                .isEqualTo(productTokenWithNewScoreOneList + productTokenWithNewScoreTwoList.reversed())
            assertOneOfEachResultCount(totalResultsByState)
        }
    }

    private fun setProductNewScoreWithToken(
        productToken: String,
        newScore: Long,
    ) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(
                session = session,
                token = productToken,
            )

            dbProduct.newScore = newScore
        }
    }
}
