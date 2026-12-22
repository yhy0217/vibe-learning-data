package com.faire.product_based_collections

import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.UrlFactory.Companion.EDIT_AS_BRAND_QUERY_PARAM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.RetailerProductBasedCollectionResponse
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.AbstractUserTester
import com.faire.users.AdminUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.getEditAsBrandToken
import com.faire.users.maker_editor.MakerEditorUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class GetRetailerProductBasedCollectionRenderableTilesTest {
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
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var product: Product
    private lateinit var owningBrandUser: BrandUserTester
    private lateinit var collection: ProductBasedCollection

    @Before
    fun setup() {
        val owningBrand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(owningBrand)
        owningBrandUser = brandUserTesterFactory.create(owningBrand)
        collection = owningBrandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = owningBrandUser.brandToken,
                thumbnailImage = owningBrandUser.uploadImage(),
            ),
        )
    }

    @Test
    fun `retailer gets logged-in renderable tiles and no legacy tiles`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, true)

        val response = getCollection(retailerUserTesterFactory.create())

        assertLegacyTileFieldsCleared(response)
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken }).containsExactly(product.token)
        assertThat(response.renderableProductTiles).allSatisfy { tile ->
            assertThat(tile.productInfo?.price?.display).isNotNull()
        }
    }

    @Test
    fun `logged-out visitor with a surface container gets restricted renderable tiles and no legacy tiles`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, true)

        val response = getCollection(
            anonymousUserTesterFactory.create(),
            productSurfaceContainer = ProductSurfaceContainer.PRODUCT_BASED_COLLECTION_PRODUCTS,
        )

        assertLegacyTileFieldsCleared(response)
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken }).containsExactly(product.token)
        assertThat(response.renderableProductTiles).allSatisfy { tile ->
            assertThat(tile.productInfo?.price?.restricted).isNotNull()
            assertThat(tile.productInfo?.price?.display).isNull()
        }
    }

    @Test
    fun `logged-out visitor without a surface container gets only the retail price`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, true)

        val response = getCollection(anonymousUserTesterFactory.create())

        assertLegacyTileFieldsCleared(response)
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken }).containsExactly(product.token)
        assertThat(response.renderableProductTiles).allSatisfy { tile ->
            val price = tile.productInfo!!.price!!
            assertThat(price.restricted).isNull()
            assertThat(price.display!!.formattedRetailPrice).isNotBlank()
            assertThat(price.display!!.formattedWholesalePrice).isNull()
            assertThat(price.display!!.formattedDiscountPrice).isNull()
        }
    }

    @Test
    fun `brand user gets logged-in renderable tiles even when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)

        assertLoggedInRenderableTiles(getCollection(owningBrandUser))
    }

    @Test
    fun `admin gets logged-in renderable tiles even when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)

        assertLoggedInRenderableTiles(getCollection(adminUserTesterFactory.create()))
    }

    @Test
    fun `admin editing as brand gets logged-in renderable tiles even when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        val adminUser = adminUserTesterFactory.create()
        adminUser.directlyCallGetEndpoint<RetailerProductBasedCollectionResponse>(
            path = "/api/product-based-collections/{product_based_collection_token}/retailer",
            pathParams = mapOf(
                "product_based_collection_token" to collection.token!!.toToken<PRODUCT_BASED_COLLECTION>(),
            ),
            queryParams = mapOf(EDIT_AS_BRAND_QUERY_PARAM to owningBrandUser.brandToken),
        )

        assertThat(adminUser.getEditAsBrandToken().editingAsBrandToken).isEqualTo(owningBrandUser.brandToken)
        assertLoggedInRenderableTiles(getCollection(adminUser))
    }

    @Test
    fun `maker editor gets logged-in renderable tiles even when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)

        assertLoggedInRenderableTiles(getCollection(makerEditorUserTesterFactory.create()))
    }

    @Test
    fun `no renderable tiles when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)

        val retailerResponse = getCollection(retailerUserTesterFactory.create())
        val anonymousResponse = getCollection(anonymousUserTesterFactory.create())

        assertThat(listOf(retailerResponse, anonymousResponse)).allSatisfy { response ->
            assertThat(response.productTiles.map { it.product?.token }).containsExactly(product.token)
            assertThat(response.renderableProductTiles).isEmpty()
        }
    }

    private fun getCollection(
        userTester: AbstractUserTester,
        productSurfaceContainer: ProductSurfaceContainer? = null,
    ): RetailerProductBasedCollectionResponse =
        userTester.getRetailerProductBasedCollection(
            token = collection.token!!.toToken(),
            productSurfaceContainer = productSurfaceContainer,
        )

    private fun assertLoggedInRenderableTiles(response: RetailerProductBasedCollectionResponse) {
        assertLegacyTileFieldsCleared(response)
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken }).containsExactly(product.token)
        assertThat(response.renderableProductTiles).allSatisfy { tile ->
            assertThat(tile.productInfo?.price?.display).isNotNull()
        }
    }

    private fun assertLegacyTileFieldsCleared(response: RetailerProductBasedCollectionResponse) {
        assertThat(response.productTiles).isEmpty()
        assertThat(response.showVerticalImagery).isNull()
    }
}
