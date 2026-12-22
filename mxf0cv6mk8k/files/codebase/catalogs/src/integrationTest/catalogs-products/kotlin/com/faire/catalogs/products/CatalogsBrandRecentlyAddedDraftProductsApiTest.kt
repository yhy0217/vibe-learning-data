package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsCountRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * This file contains tests for "Enable Bulk Editor for Post-Activation Brands" feature
 * PRD: https://www.notion.so/faire/Bulk-Editor-for-Post-Activation-Brands-6a62bd0c571b403f909aad0048a5aeec
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandRecentlyAddedDraftProductsApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `getBrandRecentlyAddedDraftProducts has default paginationData`() {
        val draftProducts = (1..3).map { createDraftProduct() }

        val response = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                recentDays = 7,
            ),
        )

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(3L)
        }
        assertThat(response.nextRequest).isNull()
        assertThat(response.products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts.map { it.token })
    }

    @Test
    fun `getBrandRecentlyAddedDraftProducts is paginated`() {
        val draftProducts1 = (1..3).map { createDraftProduct() }
        clock.advance(1, TimeUnit.DAYS)
        val draftProducts2 = (4..6).map { createDraftProduct() }
        clock.advance(1, TimeUnit.DAYS)
        val draftProducts3 = (7..8).map { createDraftProduct() }

        val response1 = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
                recentDays = 7,
            ),
        )

        with(response1.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(3L)
            assertThat(pageCount).isEqualTo(3L)
            assertThat(totalResults).isEqualTo(8L)
        }

        val expectedNextRequest1 = GetBrandRecentlyAddedDraftProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 2, pageSize = 3),
            recentDays = 7,
        )
        assertThat(response1.nextRequest).isEqualTo(expectedNextRequest1)
        assertThat(response1.products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts1.map { it.token })

        val response2 = brandUser.getBrandRecentlyAddedDraftProducts(expectedNextRequest1)

        with(response2.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(3L)
            assertThat(pageCount).isEqualTo(3L)
            assertThat(totalResults).isEqualTo(8L)
        }

        val expectedNextRequest2 = GetBrandRecentlyAddedDraftProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 3, pageSize = 3),
            recentDays = 7,
        )
        assertThat(response2.nextRequest).isEqualTo(expectedNextRequest2)
        assertThat(response2.products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts2.map { it.token })

        val response3 = brandUser.getBrandRecentlyAddedDraftProducts(expectedNextRequest2)

        with(response3.paginationData!!) {
            assertThat(pageNumber).isEqualTo(3)
            assertThat(pageSize).isEqualTo(3L)
            assertThat(pageCount).isEqualTo(3L)
            assertThat(totalResults).isEqualTo(8L)
        }
        assertThat(response3.nextRequest).isNull()
        assertThat(response3.products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts3.map { it.token })
    }

    @Test
    fun `getBrandRecentlyAddedDraftProducts has default recentDays`() {
        createDraftProduct()
        clock.advance(8, TimeUnit.DAYS)
        val draftProduct = createDraftProduct()

        val response = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
            ),
        )

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
        }
        assertThat(response.nextRequest).isNull()

        // default recentDays to 7
        assertThat(response.products.single().token).isEqualTo(draftProduct.token)
    }

    @Test
    fun `getBrandRecentlyAddedDraftProducts fetches draft products created within recentDays`() {
        val draftProduct1 = createDraftProduct()
        clock.advance(3, TimeUnit.DAYS)
        val draftProduct2 = createDraftProduct()
        clock.advance(2, TimeUnit.DAYS)
        val draftProduct3 = createDraftProduct()
        clock.advance(2, TimeUnit.DAYS)

        // recent 1 day
        val response1 = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                recentDays = 1,
            ),
        )

        with(response1.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(0)
            assertThat(totalResults).isEqualTo(0)
        }
        assertThat(response1.nextRequest).isNull()
        assertThat(response1.products).isEmpty()

        // recent 2 days
        val response2 = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                recentDays = 2,
            ),
        )

        with(response2.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
        }
        assertThat(response2.nextRequest).isNull()
        assertThat(response2.products.single().token).isEqualTo(draftProduct3.token)

        // recent 5 days
        val response3 = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                recentDays = 5,
            ),
        )

        with(response3.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2L)
        }
        assertThat(response3.nextRequest).isNull()
        assertThat(response3.products.map { it.token }).containsExactly(draftProduct2.token, draftProduct3.token)

        // recent 10 days
        val response4 = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                recentDays = 10,
            ),
        )

        with(response4.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(3L)
        }
        assertThat(response4.nextRequest).isNull()
        assertThat(response4.products.map { it.token })
            .containsExactly(draftProduct1.token, draftProduct2.token, draftProduct3.token)
    }

    @Test
    fun `getBrandRecentlyAddedDraftProducts fetches draft products only`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand)
        createDraftProduct(brandUserTester = otherBrandUser, brandToken = otherBrand.token)
        productBuilderProvider.get().build(otherBrand)

        val draftProduct = createDraftProduct()
        productBuilderProvider.get().build(brand)

        val response = brandUser.getBrandRecentlyAddedDraftProducts(
            GetBrandRecentlyAddedDraftProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                recentDays = 7,
            ),
        )

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
        }
        assertThat(response.nextRequest).isNull()
        assertThat(response.products.single().token).isEqualTo(draftProduct.token)
    }

    @Test
    fun `getBrandRecentlyAddedDraftProductsCount has default recentDays`() {
        createDraftProduct()
        clock.advance(1, TimeUnit.HOURS)

        createDraftProduct()
        clock.advance(1, TimeUnit.HOURS)

        createDraftProduct()
        clock.advance(7 * 24 - 1, TimeUnit.HOURS)

        val expectedLatestCreatedAt = clock.currentDateTime().minusHours(7 * 24 - 1).millis

        // default recentDays to 7, work well with hours
        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(),
            ),
        ) {
            assertThat(count).isEqualTo(2)
            assertThat(latestCreatedAt).isEqualTo(expectedLatestCreatedAt)
        }
    }

    @Test
    fun `getBrandRecentlyAddedDraftProductsCount return 0 count and null latestCreatedAt if no result`() {
        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 3),
            ),
        ) {
            assertThat(count).isEqualTo(0)
            assertThat(latestCreatedAt).isNull()
        }
    }

    @Test
    fun `getBrandRecentlyAddedDraftProductsCount only counts draft products`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandUser = brandUserTesterFactory.signUp(otherBrand)
        repeat(3) {
            createDraftProduct(brandUserTester = otherBrandUser, brandToken = otherBrand.token)
            productBuilderProvider.get().build(otherBrand)
        }

        repeat(2) { createDraftProduct() }
        productBuilderProvider.get().build(brand)

        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 3),
            ),
        ) {
            assertThat(count).isEqualTo(2)
            assertThat(latestCreatedAt).isEqualTo(clock.currentTimeMillis())
        }

        with(
            otherBrandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 3),
            ),
        ) {
            assertThat(count).isEqualTo(3)
            assertThat(latestCreatedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `getBrandRecentlyAddedDraftProductsCount returns the number of draft products created within recentDays and the latest created at`() {
        repeat(5) {
            createDraftProduct()
            clock.advance(1, TimeUnit.DAYS)
        }

        val expectedLatestCreatedAt = clock.currentDateTime().minusDays(1).millis

        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 1),
            ),
        ) {
            assertThat(count).isEqualTo(1)
            assertThat(latestCreatedAt).isEqualTo(expectedLatestCreatedAt)
        }

        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 3),
            ),
        ) {
            assertThat(count).isEqualTo(3)
            assertThat(latestCreatedAt).isEqualTo(expectedLatestCreatedAt)
        }

        with(
            brandUser.getBrandRecentlyAddedDraftProductsCount(
                GetBrandRecentlyAddedDraftProductsCountRequest(recentDays = 10),
            ),
        ) {
            assertThat(count).isEqualTo(5)
            assertThat(latestCreatedAt).isEqualTo(expectedLatestCreatedAt)
        }
    }

    private fun createDraftProduct(
        brandUserTester: BrandUserTester = brandUser,
        brandToken: Token<BRAND> = brand.token,
    ): Product {
        val draftProduct = brandUserTester.createProduct(product = draftProductTemplate(brandToken)).product!!
        draftProduct.assertLifecycleState(DRAFT)

        return draftProduct
    }

    private fun draftProductTemplate(brandToken: Token<BRAND>): Product {
        return Product(
            brandToken = brandToken.id,
            name = "Draft",
            lifecycleState = DRAFT,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options = listOf(
                ProductOption(
                    lifecycleState = DRAFT,
                    variations = listOf(),
                    wholesalePriceCents = 100L,
                    retailPriceCents = 200L,
                ),
            ),
        )
    }
}
