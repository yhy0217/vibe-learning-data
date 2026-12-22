package com.faire.product_based_collections

import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brand.promos.createProductBasedCollectionPromoCollection
import com.faire.catalogs.product_based_collections.exceptions.ProductBasedCollectionValidationException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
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
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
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
internal class UpdateProductBasedCollectionItemsApiTest {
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

    private lateinit var testProduct1: Product
    private lateinit var testProduct2: Product
    private lateinit var testProduct3: Product
    private lateinit var testProduct4: Product
    private lateinit var testProduct5: Product
    private lateinit var testBrand1: Brand
    private lateinit var brandUser1: BrandUserTester
    private lateinit var thumbnailImage1: Image

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        testBrand1 = brandBuilderProvider.get()
            .setName("Test Brand")
            .build()
        brandUser1 = brandUserTesterFactory.signUp(brandToken = testBrand1.token!!)

        thumbnailImage1 = brandUser1.uploadImage()

        testProduct1 = productBuilderProvider.get()
            .setName("Test Product 1")
            .build(testBrand1)

        testProduct2 = productBuilderProvider.get()
            .setName("Test Product 2")
            .build(testBrand1)

        testProduct3 = productBuilderProvider.get()
            .setName("Test Product 3")
            .build(testBrand1)

        testProduct4 = productBuilderProvider.get()
            .setName("Test Product 4")
            .build(testBrand1)

        testProduct5 = productBuilderProvider.get()
            .setName("Test Product 5")
            .build(testBrand1)
    }

    @Test
    fun `add product based collection item with an active promo, throws`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2, testProduct3),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )
        brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = pbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )

        assertThatThrownBy {
            brandUser1.updateBrandProductBasedCollectionItems(
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    createdItems = productBasedCollectionUtils.createProductBasedCollectionItems(
                        brandToken = brandUser1.brandToken,
                        testProduct1,
                    ),
                ),
                productBasedCollectionToken = pbc.token!!.toToken(),
            )
        }.isBadRequest("Cannot modify collection with a live collection promotion")
    }

    @Test
    fun `remove product based collection item with an active promo, throws`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2, testProduct3),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )
        brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = pbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )

        assertThatThrownBy {
            brandUser1.updateBrandProductBasedCollectionItems(
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    deletedItems = productBasedCollectionUtils.createProductBasedCollectionItems(
                        brandToken = brandUser1.brandToken,
                        testProduct2,
                    ),
                ),
                productBasedCollectionToken = pbc.token!!.toToken(),
            )
        }.isBadRequest("Cannot modify collection with a live collection promotion")
    }

    @Test
    fun `removing all product based collection items for PUBLISHED collection throws`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2, testProduct3),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )

        assertThat(pbc.items).hasSize(2)

        assertThatThrownBy {
            brandUser1.updateBrandProductBasedCollectionItems(
                updateRequest = UpdateProductBasedCollectionItemRequest(
                    deletedItems = pbc.items,
                ),
                productBasedCollectionToken = pbc.token!!.toToken(),
            )
        }.isServiceException(ProductBasedCollectionValidationException.Type.PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS)
    }

    @Test
    fun `repeating the same update request leaves the collection unchanged instead of failing`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )
        val collectionToken = pbc.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val updateRequest = UpdateProductBasedCollectionItemRequest(
            createdItems = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandToken = brandUser1.brandToken,
                testProduct2,
            ),
        )

        val firstResponse = brandUser1.updateBrandProductBasedCollectionItems(
            updateRequest = updateRequest,
            productBasedCollectionToken = collectionToken,
        )
        val secondResponse = brandUser1.updateBrandProductBasedCollectionItems(
            updateRequest = updateRequest,
            productBasedCollectionToken = collectionToken,
        )

        assertThat(secondResponse.items.map { it.token })
            .containsExactlyElementsOf(firstResponse.items.map { it.token })
        checkProductOrderInCollection(
            brandUser = brandUser1,
            productBasedCollectionToken = collectionToken,
            expectedProducts = listOf(testProduct2, testProduct1),
        )
    }

    @Test
    fun `update product items endpoint properly adds and removes collection items`() {
        // testProduct1 comes before testProduct2
        val productBasedCollectionResponse1 = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct1,
                    testProduct2,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        val collectionItem1 = productBasedCollectionResponse1.items[0]
        val collectionItem2 = productBasedCollectionResponse1.items[1]

        val collectionToken1 = productBasedCollectionResponse1.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        checkProductOrderInCollection(
            brandUser = brandUser1,
            productBasedCollectionToken = collectionToken1,
            expectedProducts = listOf(testProduct1, testProduct2),
            productBasedCollectionItemsResponse = productBasedCollectionResponse1.items,
        )

        // testProduct5 and testProduct4 are added to the beginning of the collection
        val createResponse = brandUser1.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandToken = brandUser1.brandToken,
                    testProduct5,
                    testProduct4,
                ),
            ),
            productBasedCollectionToken = collectionToken1,
        )

        checkProductOrderInCollection(
            brandUser = brandUser1,
            productBasedCollectionToken = collectionToken1,
            expectedProducts = listOf(testProduct5, testProduct4, testProduct1, testProduct2),
            productBasedCollectionItemsResponse = createResponse.items,
        )

        // testProduct1 is removed from the collection
        val deleteResponse = brandUser1.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                deletedItems = listOf(collectionItem1),
            ),
            productBasedCollectionToken = collectionToken1,
        )

        checkProductOrderInCollection(
            brandUser = brandUser1,
            productBasedCollectionToken = collectionToken1,
            expectedProducts = listOf(testProduct5, testProduct4, testProduct2),
            productBasedCollectionItemsResponse = deleteResponse.items,
        )

        // testProduct3 and testProduct1 are added to the beginning of the collection
        // testProduct2 is removed from the collection
        val deleteAndCreatedResponse = brandUser1.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                createdItems = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandToken = brandUser1.brandToken,
                    testProduct3,
                    testProduct1,
                ),
                deletedItems = listOf(collectionItem2),
            ),
            productBasedCollectionToken = collectionToken1,
        )

        checkProductOrderInCollection(
            brandUser = brandUser1,
            productBasedCollectionToken = collectionToken1,
            expectedProducts = listOf(testProduct3, testProduct1, testProduct5, testProduct4),
            productBasedCollectionItemsResponse = deleteAndCreatedResponse.items,
        )
    }

    private fun checkProductOrderInCollection(
        brandUser: BrandUserTester,
        productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>,
        expectedProducts: List<Product>,
        productBasedCollectionItemsResponse: List<ProductBasedCollectionItem>? = null,
    ) {
        val expectedProductsTokens = expectedProducts.map { it.token }

        if (productBasedCollectionItemsResponse != null) {
            assertThat(productBasedCollectionItemsResponse.map { it.product?.productToken })
                .containsExactlyElementsOf(expectedProductsTokens)
        }

        // Check the ordering in the database
        assertProductBasedCollectionItemsOrdering(
            collectionToken = productBasedCollectionToken,
            expectedOrdering = expectedProducts,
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
        expectedOrdering: List<Product>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                session = session,
                token = collectionToken,
            )

            for ((index, collectionItem) in dbProductBasedCollection.getActiveItems().sortedBy { it.ordering }.withIndex()) {
                assertThat(collectionItem.product.token.id).isEqualTo(expectedOrdering[index].token)
                assertThat(collectionItem.ordering).isEqualTo(index)
            }
        }
    }
}
