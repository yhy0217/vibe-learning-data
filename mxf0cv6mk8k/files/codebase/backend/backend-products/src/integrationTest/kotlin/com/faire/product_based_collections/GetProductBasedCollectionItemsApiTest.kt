package com.faire.product_based_collections

import com.faire.api.isUnauthorized
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class GetProductBasedCollectionItemsApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var testScenarioFactory: GetProductBasedCollectionItemsTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var testProduct4: Product
    private lateinit var preorderProduct: Product
    private lateinit var testBrand1: Brand
    private lateinit var brandUser1: BrandUserTester
    private lateinit var brandUser2: BrandUserTester
    private lateinit var thumbnailImage1: Image

    @Before
    fun setup() {
        val scenario = testScenarioRunner.setup(testScenarioFactory)
        testBrand1 = scenario.testBrand1
        brandUser1 = scenario.brandUser1
        brandUser2 = scenario.brandUser2
        thumbnailImage1 = scenario.thumbnailImage1
        testProduct4 = scenario.testProduct4
        preorderProduct = scenario.preorderProduct
    }

    @Test
    fun `product based collection items are not fetched if flag is false`() {
        val product = productBuilderProvider.get().build(testBrand1)

        val collectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // when fetchItems is not set, items are fetched
        assertThat(brandUser1.getBrandProductBasedCollection(collectionToken).productCollection!!.items).hasSize(1)

        // when fetchItems is set to false, items are not fetched
        assertThat(
            brandUser1.getBrandProductBasedCollection(
                token = collectionToken,
                fetchItems = false,
            ).productCollection!!.items,
        ).isEmpty()
    }

    @Test
    fun `product based collection items endpoint is paginated`() {
        val products = listOf(
            productBuilderProvider.get().build(testBrand1),
            productBuilderProvider.get().build(testBrand1),
            productBuilderProvider.get().build(testBrand1),
            productBuilderProvider.get().build(testBrand1),
            productBuilderProvider.get().build(testBrand1),
        )

        val productTokens = products.map { it.token }

        val collectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // first page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // still first page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                page = 1,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // still first page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                page = 0,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // still first page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                page = -1,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // second page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                page = 2,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.drop(2).take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(2)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // third page
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                page = 3,
                pageSize = 2,
            ),
        ) {
            assertThat(items).hasSize(1)
            assertThat(productTokens.drop(4).take(2))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(3)
            assertThat(pagination.pageSize).isEqualTo(2)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(3)
        }

        // all items when page size is not specified and items are less than 20
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
            ),
        ) {
            assertThat(items).hasSize(5)
            assertThat(productTokens)
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(50)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(1)
        }

        // all items when page size is not specified and items are less than 20
        with(
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = collectionToken,
                offset = 3,
            ),
        ) {
            assertThat(items).hasSize(2)
            assertThat(productTokens.drop(3))
                .containsExactlyInAnyOrderElementsOf(items.map { it.product?.productToken })

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(50)
            assertThat(pagination.totalResults).isEqualTo(5)
            assertThat(pagination.pageCount).isEqualTo(1)
        }
    }

    @Test
    fun `product based collection items endpoint validated fetching from different brand`() {
        val product = productBuilderProvider.get().build(testBrand1)
        val brand1Collection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // brand 2 cannot fetch items from brand 1 collection
        assertThatThrownBy {
            brandUser2.getProductBasedCollectionItems(
                productBasedCollectionToken = brand1Collection,
            )
        }.isUnauthorized()

        // brand 1 can fetch items from brand 1 collection
        assertThatNoException().isThrownBy {
            brandUser1.getProductBasedCollectionItems(
                productBasedCollectionToken = brand1Collection,
            )
        }
    }

    @Test
    fun `product based collection items endpoint enriches product fields`() {
        // Creates a collection with two products
        val productBasedCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct4,
                    preorderProduct,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val itemsResponse = brandUser1.getProductBasedCollectionItems(
            productBasedCollectionToken = productBasedCollectionToken,
        )

        val productBasedCollectionProduct1 = itemsResponse.items.first().product!!
        val productBasedCollectionProduct2 = itemsResponse.items.last().product!!

        productBasedCollectionUtils.assertProductBasedCollectionProductFields(
            productBasedCollectionProduct = productBasedCollectionProduct1,
            expectedSellingMethods = "Case pack",
            minOptionWholesalePrice = FaireMoney(1000, currency = "USD"),
            maxOptionWholesalePrice = FaireMoney(2000, currency = "USD"),
            minOptionRetailPrice = FaireMoney(2000, currency = "USD"),
            maxOptionRetailPrice = FaireMoney(4000, currency = "USD"),
            brandCode = "Multiple", // product_based_collections.edit.product_multiple_sku.value
        )

        productBasedCollectionUtils.assertProductBasedCollectionProductFields(
            productBasedCollectionProduct = productBasedCollectionProduct2,
            expectedSellingMethods = "Open sizing",
            minOptionWholesalePrice = FaireMoney(4000, currency = "USD"),
            maxOptionWholesalePrice = FaireMoney(4000, currency = "USD"),
            minOptionRetailPrice = FaireMoney(8000, currency = "USD"),
            maxOptionRetailPrice = FaireMoney(8000, currency = "USD"),
            brandCode = "Multiple", // product_based_collections.edit.product_multiple_sku.value
            expectedNonNullShipDate = true,
        )
    }

    private data class GetProductBasedCollectionItemsTestScenario(
        val testBrand1: Brand,
        val brandUser1: BrandUserTester,
        val brandUser2: BrandUserTester,
        val thumbnailImage1: Image,
        val testProduct4: Product,
        val preorderProduct: Product,
    ) : TestScenario {
        @Singleton
        class Factory @Inject private constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val clock: TestClock,
        ) : TestScenarioFactory<GetProductBasedCollectionItemsTestScenario>() {
            override fun create(): GetProductBasedCollectionItemsTestScenario {
                val testBrand1 = brandBuilderProvider.get()
                    .setName("Test Brand")
                    .build()
                val testBrand2 = brandBuilderProvider.get()
                    .setName("Test Brand 2")
                    .build()
                val brandUser1 = brandUserTesterFactory.signUp(brandToken = testBrand1.token!!)
                val brandUser2 = brandUserTesterFactory.signUp(brandToken = testBrand2.token!!)
                val thumbnailImage1 = brandUser1.uploadImage()
                val expectedShippingDate = clock.currentDateTime().plusMonths(1).millis

                val testProduct4 = productBuilderProvider.get()
                    .setName("Test Product 4")
                    .addProductOption(
                        productVariants = listOf(
                            ProductVariation("size", "S"),
                        ),
                        brandCode = "small-sku",
                    ) {
                        prices(
                            listOf(
                                buildUsaPrice(wholesalePriceMinor = 10_00),
                                buildEuropePrice(wholesalePriceMinor = 7_50),
                            ),
                        )
                    }
                    .addProductOption(
                        productVariants = listOf(
                            ProductVariation("size", "M"),
                        ),
                        brandCode = "medium-sku",
                    ) {
                        prices(
                            listOf(
                                buildUsaPrice(wholesalePriceMinor = 15_00),
                                buildEuropePrice(wholesalePriceMinor = 12_50),
                            ),
                        )
                    }
                    .addProductOption(
                        productVariants = listOf(
                            ProductVariation("size", "L"),
                        ),
                        brandCode = "large-sku",
                    ) {
                        prices(
                            listOf(
                                buildUsaPrice(wholesalePriceMinor = 20_00),
                                buildEuropePrice(wholesalePriceMinor = 17_50),
                            ),
                        )
                    }
                    .build(testBrand1)

                val preorderProduct = productBuilderProvider.get()
                    .setName("Preorderable Product")
                    .setPreorderable(true)
                    .setUnitMultiplier(1L)
                    .setPerStyleMinOrderQuantity(12L)
                    .withVariations(
                        listOf(
                            ProductVariation("size", "small"),
                            ProductVariation("size", "large"),
                        ),
                    )
                    .setPricesByWholesale(4000)
                    .setExpectedShipDate(expectedShippingDate)
                    .build(testBrand1)

                return GetProductBasedCollectionItemsTestScenario(
                    testBrand1 = testBrand1,
                    brandUser1 = brandUser1,
                    brandUser2 = brandUser2,
                    thumbnailImage1 = thumbnailImage1,
                    testProduct4 = testProduct4,
                    preorderProduct = preorderProduct,
                )
            }
        }
    }
}
