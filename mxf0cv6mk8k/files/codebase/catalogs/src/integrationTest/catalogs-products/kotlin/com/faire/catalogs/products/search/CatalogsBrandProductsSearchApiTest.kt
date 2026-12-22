package com.faire.catalogs.products.search

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.internal_product_reviews.createInternalProductReview
import com.faire.catalogs.internal_product_reviews.updateInternalProductReview
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getBrandProducts
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.common.runIf
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.campaigns.CoreBrandMarketingSetting
import com.faire.proto.data.Image
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.languages.Language
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsSearchApiTest : CatalogsBrandProductsSearchTestBase() {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `search returns multiple products`() {
        assertThat(brandUser.getBrandProducts().products).isEmpty()
        productBuilderProvider.get().build(brand)
        assertThat(brandUser.getBrandProducts().products).hasSize(1)
        productBuilderProvider.get().build(brand)
        assertThat(brandUser.getBrandProducts().products).hasSize(2)
    }

    @Test
    fun `search returns products in every request state`() {
        makeTestProducts()

        with(brandUser.getBrandProducts()) {
            assertThat(products).hasSize(5)
            assertThat(paginationData!!.totalResults).isEqualTo(5)
            assertOneOfEachResultCount(totalResultsByState)
        }
    }

    @Test
    fun `search returns all products with same name`() {
        assertThat(brandUser.getBrandProducts().products).isEmpty()
        productBuilderProvider.get().setName("test").build(brand)
        productBuilderProvider.get().setName("test").build(brand)
        assertThat(brandUser.getBrandProducts().products).hasSize(2)
        assertThat(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ).products,
        ).hasSize(2)
    }

    @Test
    fun `test search query`() {
        val testProducts = makeTestProducts()

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(query = "active"),
                ),
            ),
        ) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrder(testProducts.active.token, testProducts.inactive.token)
            assertThat(paginationData!!.totalResults).isEqualTo(2)
            assertThat(totalResultsByState).isEqualTo(
                mapOf(
                    GetBrandProductsRequest.StateCategory.DRAFT.toString() to 0L,
                    GetBrandProductsRequest.StateCategory.ACTIVE.toString() to 1L,
                    GetBrandProductsRequest.StateCategory.INACTIVE.toString() to 1L,
                    GetBrandProductsRequest.StateCategory.OUT_OF_STOCK.toString() to 0L,
                    GetBrandProductsRequest.StateCategory.BACKORDERED.toString() to 0L,
                    GetBrandProductsRequest.StateCategory.PUBLISHED.toString() to 1L,
                    GetBrandProductsRequest.StateCategory.UNPUBLISHED.toString() to 1L,
                ),
            )
        }
    }

    @Test
    fun `test search query on product options SKU code`() {
        productBuilderProvider.get()
            .setName("test1")
            .setLifecycleState(PUBLISHED)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("color", "red")),
                    brandCode = "1234",
                    lifecycleState = Product.LifecycleState.SOFT_DELETED,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("color", "blue")),
                ),
            )
            .build(brand)

        val productSKU4567 = productBuilderProvider.get()
            .setName("test2")
            .setLifecycleState(PUBLISHED)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("color", "red")),
                    brandCode = "4567",
                ),
                ProductOption(
                    variations = listOf(ProductVariation("color", "blue")),
                ),
            )
            .build(brand)

        // search for product options' SKU code only for non-soft deleted options
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(query = "1234"),
                ),
            ),
        ) {
            assertThat(products).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(query = "4"),
                ),
            ),
        ) {
            assertThat(products.single().token).isEqualTo(productSKU4567.token)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(query = "45"),
                ),
            ),
        ) {
            assertThat(products.single().token).isEqualTo(productSKU4567.token)
            assertThat(paginationData!!.totalResults).isEqualTo(1)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // search for product options' SKU code only for non-soft deleted options
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(query = "1234"),
                ),
            ),
        ) {
            assertThat(products).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(query = "67"),
                ),
            ),
        ) {
            assertThat(products).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }

    @Test
    @RunJobs
    fun `newly created products have source populated when searching`() {
        brandUser.createProduct(
            productTemplate("Active", PUBLISHED, brand.token),
        ).product!!.token

        val uploadedInactiveProduct = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.ACTIVE),
            ),
        ).products.single()

        assertThat(uploadedInactiveProduct.createdWith).isEqualTo(BRAND_PORTAL_SINGLE_PRODUCT)

        // Fetch from the single product endpoint, verify also works
        assertThat(brandUser.getProduct(uploadedInactiveProduct.token!!).createdWith)
            .isEqualTo(BRAND_PORTAL_SINGLE_PRODUCT)
    }

    @Test
    fun `test pagination`() {
        val variations = listOf(
            ProductVariation("size", "S"),
            ProductVariation("size", "M"),
            ProductVariation("size", "L"),
        )
        val images = listOf(Image(url = "https://images.com/product1", type = Image.Type.HERO))

        // create 2 multivariant products for each state category
        for (stateCategory in GetBrandProductsRequest.StateCategory.entries) {
            val lifecycleState = when (stateCategory) {
                GetBrandProductsRequest.StateCategory.DRAFT -> DRAFT
                GetBrandProductsRequest.StateCategory.INACTIVE -> UNPUBLISHED
                else -> PUBLISHED
            }

            repeat(2) { i ->
                val backorderedDateMillis = clock.currentDateTime().plusDays(60).millis
                val draftProduct = productBuilderProvider.get()
                    .setName("Multivariant Product $stateCategory #$i")
                    .setImages(images)
                    .setLifecycleState(lifecycleState)
                    .withVariations(variations)
                    .getDraftProduct(brand.token.id)
                    .runIf(stateCategory == GetBrandProductsRequest.StateCategory.OUT_OF_STOCK) {
                        copy(options = this.options.map { it.copy(availableUnits = -1) })
                    }
                    .runIf(stateCategory == GetBrandProductsRequest.StateCategory.BACKORDERED) {
                        copy(
                            state = Product.State.SALES_PAUSED,
                            backorderedUntilDate = backorderedDateMillis,
                            options = this.options.map { option ->
                                option.copy(
                                    lifecycleState = lifecycleState,
                                    state = Product.State.SALES_PAUSED,
                                    backorderedUntilDate = backorderedDateMillis,
                                )
                            },
                        )
                    }

                brandUser.createProduct(draftProduct)

                clock.advance(1, TimeUnit.DAYS)
            }
        }

        // get everything
        with(brandUser.getBrandProducts()) {
            assertThat(products).hasSize(14)
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 2,
                active = 6,
                inactive = 2,
                outOfStock = 2,
                backordered = 2,
            )

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageCount).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(20L)
            assertThat(pagination.totalResults).isEqualTo(14L)
        }

        // Make sure that the pagination works with various params
        val requests = listOf(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 10),
            ),
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 10),
                productFilters = BrandProductsFilterRequest(query = "Product"),
            ),
        )
        for (request in requests) {
            var response = brandUser.getBrandProducts(request)
            with(response) {
                assertThat(products).hasSize(10)
                assertTotalResultsCounts(
                    totalResultsByState = totalResultsByState,
                    draft = 2,
                    active = 6,
                    inactive = 2,
                    outOfStock = 2,
                    backordered = 2,
                )

                val pagination = paginationData!!
                assertThat(pagination.pageNumber).isEqualTo(1)
                assertThat(pagination.pageCount).isEqualTo(2L)
                assertThat(pagination.pageSize).isEqualTo(10L)
                assertThat(pagination.totalResults).isEqualTo(14L)
            }
            assertThat(response.nextRequest).isNotNull()

            response = brandUser.getBrandProducts(response.nextRequest!!)
            with(response) {
                assertThat(products).hasSize(4)
                assertTotalResultsCounts(
                    totalResultsByState = totalResultsByState,
                    draft = 2,
                    active = 6,
                    inactive = 2,
                    outOfStock = 2,
                    backordered = 2,
                )

                val pagination = paginationData!!
                assertThat(pagination.pageNumber).isEqualTo(2L)
                assertThat(pagination.pageCount).isEqualTo(2L)
                assertThat(pagination.pageSize).isEqualTo(10L)
                assertThat(pagination.totalResults).isEqualTo(14L)
            }

            assertThat(response.nextRequest).isNull()
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `can override the language of the products when searching`() {
        settingsMutator.writeSingleValue(CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN, false)
        brandUser.createProduct(
            productTemplate("Yo", PUBLISHED, brand.token),
        )

        // current behaviour
        assertThat(
            brandUser.getBrandProducts(
                request = GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ).products.single().name,
        ).isEqualTo("Yo")

        // setting off but passing in override language
        assertThat(
            brandUser.getBrandProducts(
                request = GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    overrideLanguage = Language.DEU,
                ),
            ).products.single().name,
        ).isEqualTo("Yo")

        settingsMutator.writeSingleValue(CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)

        // setting on but passing no override
        assertThat(
            brandUser.getBrandProducts(
                request = GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ).products.single().name,
        ).isEqualTo("Yo")

        // setting on and passing override
        assertThat(
            brandUser.getBrandProducts(
                request = GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    overrideLanguage = Language.DEU,
                ),
            ).products.single().name,
        ).isEqualTo("de:Yo")
    }

    @Test
    fun `when searching for out of stock products, only count those product states that are out of stock`() {
        brandUser.createProduct(
            productTemplate("Published product not out of stock", PUBLISHED, brand.token),
        )

        brandUser.createProduct(
            productTemplate("Draft product not out of stock", DRAFT, brand.token),
        )

        val publishedAndOutOfStockProduct = brandUser.createProduct(
            productTemplate("Published and out of stock product", PUBLISHED, brand.token).let { product ->
                product.copy(
                    options = product.options.map { option -> option.copy(availableUnits = -1) },
                )
            },
        ).product!!

        val unpublishedAndOutOfStockProduct = brandUser.createProduct(
            productTemplate("Unpublished and out of stock product", UNPUBLISHED, brand.token).let { product ->
                product.copy(
                    options = product.options.map { option -> option.copy(availableUnits = -1) },
                )
            },
        ).product!!

        val draftAndOutOfStockProduct = brandUser.createProduct(
            productTemplate("Draft and out of stock product", DRAFT, brand.token).let { product ->
                product.copy(
                    options = product.options.map { option -> option.copy(availableUnits = -1) },
                )
            },
        ).product!!

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(brandAvailability = Product.BrandAvailability.OUT_OF_STOCK),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(3)
            assertThat(products).containsExactlyInAnyOrder(
                createdWith(publishedAndOutOfStockProduct, BRAND_PORTAL_SINGLE_PRODUCT),
                createdWith(unpublishedAndOutOfStockProduct, BRAND_PORTAL_SINGLE_PRODUCT),
                createdWith(draftAndOutOfStockProduct, BRAND_PORTAL_SINGLE_PRODUCT),
            )
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 1,
                active = 0,
                inactive = 1,
                // only published product is counted as outOfStock
                outOfStock = 1,
                backordered = 0,
            )
        }
    }

    @Test
    fun `products that are deemed unsafe are filtered out from the search result`() {
        val unsafeProduct = brandUser.createProduct(
            productTemplate("Unsafe product", PUBLISHED, brand.token),
        ).product!!

        val safeProduct = brandUser.createProduct(
            productTemplate("Safe product", PUBLISHED, brand.token),
        ).product!!

        val unsafeProductToken = unsafeProduct.token!!.toToken<PRODUCT>()

        // Create a review for the unsafe product
        val reviewToken = Token.generate<INTERNAL_PRODUCT_REVIEW>()
        serviceEventFixture.createInternalProductReview(
            productToken = unsafeProductToken,
            token = reviewToken,
            state = InternalProductReview.State.PENDING,
        )

        // Product is not yet marked unsafe. It should be returned in the search results
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(2)
            assertThat(products).containsExactlyInAnyOrder(
                createdWith(safeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
                createdWith(unsafeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
            )
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 2,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // Mark the product as safe. It should be returned in the search results
        serviceEventFixture.updateInternalProductReview(reviewToken) {
            it.copy(state = InternalProductReview.State.APPROVED)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(2)
            assertThat(products).containsExactlyInAnyOrder(
                createdWith(safeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
                createdWith(unsafeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
            )
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 2,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // Mark the product as unsafe, but downrank it. It should be returned in the search results
        serviceEventFixture.updateInternalProductReview(reviewToken) { review ->
            review.copy(
                state = InternalProductReview.State.DENIED_QUALITY,
                resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_DOWNRANKED,
            )
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(2)
            assertThat(products).containsExactlyInAnyOrder(
                createdWith(safeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
                createdWith(unsafeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
            )
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 2,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // Mark the product as unsafe, and set resolution action to unpublish it. It should not be returned in the search results
        serviceEventFixture.updateInternalProductReview(reviewToken) { review ->
            review.copy(
                state = InternalProductReview.State.DENIED_SAFETY,
                resolutionAction = InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN,
            )
        }
        productLifecycleStateManager.unpublish(unsafeProductToken)

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(1)
            assertThat(products).containsExactlyInAnyOrder(
                createdWith(safeProduct, BRAND_PORTAL_SINGLE_PRODUCT),
            )
            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 1,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
        }

        // Unpublish the safe product. It should still be returned in search
        productLifecycleStateManager.unpublish(safeProduct.token!!.toToken())
        val unpublishedSafeProduct = brandUser.getProduct(safeProduct.token!!)
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            ),
        ) {
            assertThat(paginationData?.totalResults).isEqualTo(1)
            assertThat(products.single().copy(options = listOf())).isEqualTo(
                createdWith(unpublishedSafeProduct, BRAND_PORTAL_SINGLE_PRODUCT).copy(options = listOf()),
            )
            assertThat(products.single().options).usingRecursiveComparison()
                .ignoringFields("version", "hashCode")
                .isEqualTo(
                    createdWith(unpublishedSafeProduct, BRAND_PORTAL_SINGLE_PRODUCT).options,
                )

            assertTotalResultsCounts(
                totalResultsByState = totalResultsByState,
                draft = 0,
                active = 0,
                inactive = 1,
                outOfStock = 0,
                backordered = 0,
            )
        }
    }
}
