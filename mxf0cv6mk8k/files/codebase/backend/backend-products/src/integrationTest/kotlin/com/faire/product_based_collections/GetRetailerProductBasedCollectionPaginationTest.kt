package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_based_collections.ProductBasedCollectionSettings.ENABLE_RETAILER_COLLECTION_PAGINATION_260917
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Brand
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.RetailerProductBasedCollectionResponse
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class GetRetailerProductBasedCollectionPaginationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>
    private lateinit var retailer: RetailerUserTester

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        products = List(5) { productBuilderProvider.get().build(brand) }
        retailer = retailerUserTesterFactory.signUp()
    }

    @Test
    fun `paginates retailer collection products in collection item order`() {
        val collectionToken = createCollectionWithReversedFirstAndLastItems()

        val page1 = retailer.getRetailerProductBasedCollection(
            token = collectionToken,
            pageNumber = 1,
            pageSize = 2,
        )
        assertThat(productTokens(page1)).containsExactly(products[4].token, products[1].token)
        assertPaginationData(
            paginationData = page1.paginationData,
            expectedPageNumber = 1,
            expectedPageSize = 2,
            expectedPageCount = 3,
            expectedTotalResults = 5,
        )

        val page2 = retailer.getRetailerProductBasedCollection(
            token = collectionToken,
            pageNumber = 2,
            pageSize = 2,
        )
        assertThat(productTokens(page2)).containsExactly(products[2].token, products[3].token)
        assertPaginationData(
            paginationData = page2.paginationData,
            expectedPageNumber = 2,
            expectedPageSize = 2,
            expectedPageCount = 3,
            expectedTotalResults = 5,
        )

        val page3 = retailer.getRetailerProductBasedCollection(
            token = collectionToken,
            pageNumber = 3,
            pageSize = 2,
        )
        assertThat(productTokens(page3)).containsExactly(products[0].token)
        assertPaginationData(
            paginationData = page3.paginationData,
            expectedPageNumber = 3,
            expectedPageSize = 2,
            expectedPageCount = 3,
            expectedTotalResults = 5,
        )
    }

    @Test
    fun `returns an empty response when no products are visible`() {
        val collectionToken = createCollectionWithReversedFirstAndLastItems()

        val response = retailer.getRetailerProductBasedCollection(
            token = collectionToken,
            pageNumber = 5,
            pageSize = 2,
        )

        assertThat(productTokens(response)).isEmpty()
        assertThat(response.productCollection).isNull()
        assertThat(response.paginationData).isNull()
    }

    @Test
    fun `returns every product when the pagination toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_RETAILER_COLLECTION_PAGINATION_260917, false)
        val collectionToken = createCollectionWithReversedFirstAndLastItems()

        val response = retailer.getRetailerProductBasedCollection(
            token = collectionToken,
            pageNumber = 1,
            pageSize = 2,
        )

        assertThat(productTokens(response)).containsExactly(
            products[4].token,
            products[1].token,
            products[2].token,
            products[3].token,
            products[0].token,
        )
        assertThat(response.paginationData).isNull()
    }

    private fun createCollectionWithReversedFirstAndLastItems(): Token<PRODUCT_BASED_COLLECTION> {
        val collectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products,
                brandToken = brandUser.brandToken,
                thumbnailImage = brandUser.uploadImage(),
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val itemTokens = brandUser.getProductBasedCollectionItems(collectionToken).items.map { it.token!! }
        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = collectionToken,
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = mapOf(
                    itemTokens[0] to ProductBasedCollectionItemOrdering(oldIndex = 0, newIndex = 4),
                    itemTokens[4] to ProductBasedCollectionItemOrdering(oldIndex = 4, newIndex = 0),
                ),
            ),
        )
        return collectionToken
    }

    private fun productTokens(response: RetailerProductBasedCollectionResponse): List<String?> =
        response.productTiles.map { it.product?.token }

    private fun assertPaginationData(
        paginationData: PaginationData?,
        expectedPageNumber: Long,
        expectedPageSize: Long,
        expectedPageCount: Long,
        expectedTotalResults: Long,
    ) {
        with(paginationData!!) {
            assertThat(pageNumber).isEqualTo(expectedPageNumber)
            assertThat(pageSize).isEqualTo(expectedPageSize)
            assertThat(pageCount).isEqualTo(expectedPageCount)
            assertThat(totalResults).isEqualTo(expectedTotalResults)
        }
    }
}
