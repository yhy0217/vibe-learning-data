package com.faire.product_based_collections

import com.faire.api.isBadRequest
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest.ProductBasedCollectionItemOrdering
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class UpdateOrderingProductBasedCollectionItemsApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var testProduct1: Product
    private lateinit var testProduct2: Product
    private lateinit var testProduct3: Product
    private lateinit var testProduct4: Product
    private lateinit var testProduct5: Product
    private lateinit var testBrand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var thumbnailImage1: Image

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        testBrand = brandBuilderProvider.get()
            .setName("Test Brand")
            .build()
        brandUser = brandUserTesterFactory.signUp(brandToken = testBrand.token!!)

        thumbnailImage1 = brandUser.uploadImage()

        testProduct1 = productBuilderProvider.get()
            .setName("Test Product 1")
            .build(testBrand)

        testProduct2 = productBuilderProvider.get()
            .setName("Test Product 2")
            .build(testBrand)

        testProduct3 = productBuilderProvider.get()
            .setName("Test Product 3")
            .build(testBrand)

        testProduct4 = productBuilderProvider.get()
            .setName("Test Product 4")
            .build(testBrand)

        testProduct5 = productBuilderProvider.get()
            .setName("Test Product 5")
            .build(testBrand)
    }

    @Test
    fun `brand reordering endpoint validates the ordering by token`() {
        assertThatThrownBy {
            brandUser.updateBrandProductBasedCollectionItemsOrdering(
                orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                    orderingsByToken = mapOf(
                        Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id to ProductBasedCollectionItemOrdering(
                            oldIndex = 1,
                            newIndex = 2,
                        ),
                        Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id to ProductBasedCollectionItemOrdering(
                            oldIndex = 0,
                            newIndex = 2,
                        ),
                    ),
                ),
                productBasedCollectionToken = Token.generate(),
            )
        }.isBadRequest("newIndex must be unique")

        assertThatThrownBy {
            brandUser.updateBrandProductBasedCollectionItemsOrdering(
                orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                    orderingsByToken = mapOf(
                        Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id to ProductBasedCollectionItemOrdering(oldIndex = 1),
                    ),
                ),
                productBasedCollectionToken = Token.generate(),
            )
        }.isBadRequest("both oldIndex and newIndex must be provided for each ordering")

        assertThatThrownBy {
            brandUser.updateBrandProductBasedCollectionItemsOrdering(
                orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                    orderingsByToken = mapOf(
                        Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id to ProductBasedCollectionItemOrdering(
                            newIndex = 1,
                        ),
                    ),
                ),
                productBasedCollectionToken = Token.generate(),
            )
        }.isBadRequest("both oldIndex and newIndex must be provided for each ordering")

        assertThatThrownBy {
            brandUser.updateBrandProductBasedCollectionItemsOrdering(
                orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                    orderingsByToken = mapOf(
                        Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id to ProductBasedCollectionItemOrdering(
                            oldIndex = 1,
                            newIndex = 1,
                        ),
                    ),
                ),
                productBasedCollectionToken = Token.generate(),
            )
        }.isBadRequest("oldIndex and newIndex must be different")
    }

    @Test
    fun `brand reorders product based collections with new logic`() {
        val productBasedCollectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand collection with 5 items",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val productBasedCollectionItemsTokens = brandUser.getProductBasedCollectionItems(productBasedCollectionToken)
            .items.map { it.token!! }

        // should return the collection items in the order they were created
        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
        )

        // reordering the collection items sending first to last and second to second-last
        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = productBasedCollectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    productBasedCollectionItemsTokens[0] to ProductBasedCollectionItemOrdering(
                        oldIndex = 0,
                        newIndex = 4,
                    ),
                    productBasedCollectionItemsTokens[1] to ProductBasedCollectionItemOrdering(
                        oldIndex = 1,
                        newIndex = 3,
                    ),
                ),
            ),
        )

        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct3, testProduct4, testProduct5, testProduct2, testProduct1),
        )

        // reordering the collection items sending last to first
        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = productBasedCollectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    productBasedCollectionItemsTokens[0] to ProductBasedCollectionItemOrdering(
                        oldIndex = 4,
                        newIndex = 0,
                    ),
                ),
            ),
        )

        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct1, testProduct3, testProduct4, testProduct5, testProduct2),
        )

        // reordering 2 adjacent collection items that are not the first
        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = productBasedCollectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    productBasedCollectionItemsTokens[1] to ProductBasedCollectionItemOrdering(
                        oldIndex = 4,
                        newIndex = 3,
                    ),
                ),
            ),
        )

        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct1, testProduct3, testProduct4, testProduct2, testProduct5),
        )
    }

    @Test
    fun `brand collection items ordering is reset when gaps are detected when reordering`() {
        val productBasedCollectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand collection with 5 items",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val productBasedCollectionItemsTokens = brandUser.getProductBasedCollectionItems(productBasedCollectionToken)
            .items.map { it.token!! }

        // should return the collection items in the order they were created
        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
        )

        // shift the ordering of the third collection item to the last by 1 to create a gap
        shiftOrdering(productBasedCollectionItemsTokens.drop(2).map { it.toToken() })

        // product order is the same but the ordering is shifted by 1 from the testProduct3 to the last
        assertProductBasedCollectionItemsOrdering(
            collectionToken = productBasedCollectionToken,
            expectedProductOrdering = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
            expectedOrderings = listOf(0, 1, 3, 4, 5),
        )

        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = productBasedCollectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    productBasedCollectionItemsTokens[0] to ProductBasedCollectionItemOrdering(
                        oldIndex = 0,
                        newIndex = 3,
                    ),
                    productBasedCollectionItemsTokens[4] to ProductBasedCollectionItemOrdering(
                        oldIndex = 4,
                        newIndex = 1,
                    ),
                ),
            ),
        )

        assertProductBasedCollectionItemsOrdering(
            collectionToken = productBasedCollectionToken,
            expectedProductOrdering = listOf(testProduct4, testProduct5, testProduct3, testProduct1, testProduct2),
            expectedOrderings = listOf(0, 1, 2, 3, 4),
        )
    }

    @Test
    fun `ordering only considers active products`() {
        val productBasedCollectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand collection with 5 items",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // should return the collection items in the order they were created
        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
        )

        // deactivating the testProduct3
        serviceEventFixture.updateProduct(testProduct3.token!!.toToken()) {
            it.copy(lifecycleState = Product.LifecycleState.DRAFT)
        }

        val productBasedCollectionItemsTokens = brandUser.getProductBasedCollectionItems(productBasedCollectionToken)
            .items.map { it.token!! }

        // before reordering, the collection items should have a gap in the ordering
        assertProductBasedCollectionItemsOrdering(
            collectionToken = productBasedCollectionToken,
            expectedProductOrdering = listOf(testProduct1, testProduct2, testProduct4, testProduct5),
            expectedOrderings = listOf(0, 1, 3, 4),
        )

        // reordering the collection items sending first to last and second to second-last
        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = productBasedCollectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    productBasedCollectionItemsTokens[0] to ProductBasedCollectionItemOrdering(
                        oldIndex = 0,
                        newIndex = 3,
                    ),
                ),
            ),
        )

        // the collection items should be reordered without the deactivated product (0, 1, 2, 3)
        checkProductOrderInCollection(
            brandUser = brandUser,
            productBasedCollectionToken = productBasedCollectionToken,
            expectedProducts = listOf(testProduct5, testProduct2, testProduct4, testProduct1),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                session = session,
                token = productBasedCollectionToken,
            )

            val deactivatedItem = dbProductBasedCollection.items.single { it.product.token.id == testProduct3.token }

            // the deactivated item should have the old ordering
            assertThat(deactivatedItem.ordering).isEqualTo(2)
        }
    }

    @Test
    fun `brand reordering endpoint rejects out of range index and throw bad request`() {
        val productBasedCollectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, testProduct3, testProduct4, testProduct5),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand collection with 5 items",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val productBasedCollectionItemsTokens = brandUser.getProductBasedCollectionItems(productBasedCollectionToken)
            .items.map { it.token!! }

        // Create a gap so we exercise the "gap detected" fallback path.
        shiftOrdering(productBasedCollectionItemsTokens.drop(2).map { it.toToken() })

        assertThatThrownBy {
            brandUser.updateBrandProductBasedCollectionItemsOrdering(
                productBasedCollectionToken = productBasedCollectionToken,
                orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                    orderingsByToken = mapOf(
                        productBasedCollectionItemsTokens[0] to ProductBasedCollectionItemOrdering(
                            oldIndex = 0,
                            newIndex = 5, // out of range for 5 active items
                        ),
                    ),
                ),
            )
        }.isBadRequest("index must be within [0, 4], items in this collection likely changed.")
    }

    private fun checkProductOrderInCollection(
        brandUser: BrandUserTester,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        expectedProducts: List<Product>,
    ) {
        val expectedProductsTokens = expectedProducts.map { it.token }

        // Check the ordering in the fetch items response
        assertThat(
            brandUser.getProductBasedCollectionItems(productBasedCollectionToken)
                .items.map { it.product?.productToken },
        ).containsExactlyElementsOf(expectedProductsTokens)

        // Check the ordering in the database
        assertProductBasedCollectionItemsOrdering(
            collectionToken = productBasedCollectionToken,
            expectedProductOrdering = expectedProducts,
        )

        // Check the ordering in the Brand API
        val collectionMetadata = brandUser.getBrandProductBasedCollection(productBasedCollectionToken)
        assertThat(collectionMetadata.productCollection?.items?.map { it.product?.productToken })
            .containsExactlyElementsOf(expectedProductsTokens)

        // Check the ordering in the Retailer API
        val retailer = retailerUserTesterFactory.signUp()
        assertThat(
            retailer.getRetailerProductBasedCollection(productBasedCollectionToken).productTiles
                .map { it.product?.token },
        ).containsExactlyElementsOf(expectedProductsTokens)
    }

    private fun assertProductBasedCollectionItemsOrdering(
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        expectedProductOrdering: List<Product>,
        expectedOrderings: List<Int> = listOf(),
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                session = session,
                token = collectionToken,
            )

            for ((index, collectionItem) in dbProductBasedCollection.getActiveItems().sortedBy { it.ordering }.withIndex()) {
                assertThat(collectionItem.product.token.id).isEqualTo(expectedProductOrdering[index].token)

                val expectedOrdering = if (expectedOrderings.isEmpty()) index else expectedOrderings[index]
                assertThat(collectionItem.ordering).isEqualTo(expectedOrdering)
            }
        }
    }

    private fun shiftOrdering(tokens: List<Token<PRODUCT_BASED_COLLECTION_ITEM>>, shiftBy: Int = 1) {
        transactor.callPrimary { session ->
            val dbCollections = ProductBasedCollectionItemQueries.findAllByTokens(
                session = session,
                tokens = tokens,
            )

            for (collection in dbCollections) {
                collection.ordering = collection.ordering?.plus(shiftBy)
                session.update(collection)
            }
        }
    }
}
