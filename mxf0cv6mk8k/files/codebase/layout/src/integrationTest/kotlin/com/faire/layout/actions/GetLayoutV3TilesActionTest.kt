package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Tile
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class GetLayoutV3TilesActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `can call bulk product tiles endpoint`() {
        val brand = testSetupHelper.createBrand()

        val product1 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Sky Blue Jeans",
        )

        val product2 = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Blood Red Shorts",
        )

        with(retailerUser.getBulkProductTiles(setOf())) {
            assertThat(requestId).isNotNull()
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles).isEmpty()
            assertThat(brandsByToken).isEmpty()
        }

        val requestIds = mutableListOf<String>()

        with(retailerUser.getBulkProductTiles(setOf(product2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.single().productInfo?.name?.value_).isEqualTo("Blood Red Shorts")
            assertThat(brandsByToken).containsKey(brand.token.id)
            assertThat(brandsByToken.getValue(brand.token.id).name).isEqualTo(brand.name)
        }

        with(retailerUser.getBulkProductTiles(setOf(product1.token, product2.token))) {
            assertThat(requestId).isNotNull()
            requestIds.add(requestId!!)

            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.productInfo?.name?.value_ })
                .containsExactly("Sky Blue Jeans", "Blood Red Shorts")
            assertThat(brandsByToken).containsKey(brand.token.id)
            assertThat(brandsByToken.getValue(brand.token.id).name).isEqualTo(brand.name)
        }

        assertThat(impressionTester.getImpressionRequests()).allSatisfy { it.path == "layout-fetch-bulk-product-tiles" }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(3)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isIn(requestIds)
            assertThat(impression.productToken).isIn(product1.token.id, product2.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.requestId).isNotNull()
            assertThat(impression.impressionId).isNotNull()
        }
    }

    @Test
    fun `bulk product tiles endpoint filters restricted products and skipped brands`() {
        val visibleBrand = testSetupHelper.createBrand()
        val restrictedBrand = testSetupHelper.createBrand()
        val hiddenBrand = testSetupHelper.createBrand(squaredImage = null)
        val visibleProduct = testSetupHelper.createProductForBrand(
            brandToken = visibleBrand.token,
            name = "Visible Denim Jacket",
        )
        val restrictedProduct = testSetupHelper.createProductForBrand(
            brandToken = restrictedBrand.token,
            lifecycleState = DRAFT,
            state = NOT_FOR_SALE,
            name = "Draft Denim Jacket",
        )
        val hiddenBrandProduct = testSetupHelper.createProductForBrand(
            brandToken = hiddenBrand.token,
            name = "No Brand Image Denim Jacket",
        )

        val response = retailerUser.getBulkProductTiles(
            setOf(restrictedProduct.token, hiddenBrandProduct.token, visibleProduct.token),
        )
        val responseRequestId = response.requestId!!

        with(response) {
            assertThat(productTiles).isEmpty()
            assertThat(renderableProductTiles.map { it.productInfo?.name?.value_ })
                .containsExactly("Visible Denim Jacket")
            assertThat(brandsByToken).containsOnlyKeys(visibleBrand.token.id)
        }

        with(impressionTester.getProductImpressions().single()) {
            assertThat(requestId).isEqualTo(responseRequestId)
            assertThat(productToken).isEqualTo(visibleProduct.token.id)
        }
    }

    @Test
    fun `bulk product tiles endpoint returns renderable tiles instead of legacy tiles for a retailer when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204, true)
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Sky Blue Jeans")
        val product2 = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Blood Red Shorts")

        val response = retailerUser.getBulkProductTiles(setOf(product1.token, product2.token))

        assertThat(response.productTiles).isEmpty()
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken })
            .containsExactly(product1.token.id, product2.token.id)
        assertThat(response.renderableProductTiles.map { it.brandInfo?.brandToken }).containsOnly(brand.token.id)
        assertThat(response.renderableProductTiles.map { it.metadata?.loggingMetadata?.impressionId })
            .containsExactlyElementsOf(impressionTester.getProductImpressions().map { it.impressionId })
    }

    @Test
    fun `bulk product tiles endpoint builds renderable tiles with the requested variant`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204, true)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Sky Blue Jeans")

        val response = retailerUser.getBulkProductTiles(
            productTokens = setOf(product.token),
            renderableProductTileVariant = Tile.ProductTileVariant.EVALUATE_TILE,
        )

        assertThat(response.productTiles).isEmpty()
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken })
            .containsExactly(product.token.id)
        assertThat(response.renderableProductTiles.single().brandInfo).isNull()
    }

    @Test
    fun `bulk product tiles endpoint returns only legacy tiles for a retailer when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204, false)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Sky Blue Jeans")

        val response = retailerUser.getBulkProductTiles(setOf(product.token))

        assertThat(response.productTiles.map { it.product!!.name }).containsExactly("Sky Blue Jeans")
        assertThat(response.renderableProductTiles).isEmpty()
    }

    @Test
    fun `bulk product tiles endpoint returns renderable tiles for a logged-out visitor when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204, true)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, name = "Sky Blue Jeans")

        val response = anonymousUserTesterFactory.create().getBulkProductTiles(setOf(product.token))

        assertThat(response.productTiles).isEmpty()
        assertThat(response.renderableProductTiles.map { it.metadata?.productToken })
            .containsExactly(product.token.id)
    }

    @Test
    fun `can call bulk brand tiles endpoint with single brand`() {
        val brand = testSetupHelper.createBrand(name = "Blood Red Brand")

        with(retailerUser.getBulkBrandTiles(setOf())) {
            assertThat(requestId).isNotNull()
            assertThat(brandTiles).isEmpty()
        }

        val response = retailerUser.getBulkBrandTiles(setOf(brand.token))
        with(response) {
            assertThat(requestId).isNotNull()
            assertThat(brandTiles.single().impressionId).isNotNull()
            assertThat(brandTiles.single().name).isEqualTo("Blood Red Brand")
        }

        val impressionRequest = impressionTester.getImpressionRequests().last()
        with(impressionRequest) {
            assertThat(requestId).isEqualTo(response.requestId)
            assertThat(path).isEqualTo("layout-fetch-bulk-brand-tiles")
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(1)
        assertThat(brandImpressions.single()).satisfies { impression ->
            assertThat(impression.requestId).isEqualTo(response.requestId)
            assertThat(impression.brandToken).isEqualTo(brand.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.dataFetchCandidateId).isEqualTo(response.brandTiles.single().impressionId)
        }
    }

    @Test
    fun `can call bulk brand tiles endpoint with multiple brands`() {
        val brand1 = testSetupHelper.createBrand(name = "Sky Blue Brand")
        val brand2 = testSetupHelper.createBrand(name = "Blood Red Brand")

        // Duplicate brand tokens should be ignored
        val response = retailerUser.getBulkBrandTiles(setOf(brand1.token, brand1.token, brand2.token))
        with(response) {
            assertThat(requestId).isNotNull()
            assertThat(brandTiles.map { it.name }).containsExactly("Sky Blue Brand", "Blood Red Brand")
            assertThat(brandTiles).allSatisfy { tile ->
                assertThat(tile.impressionId).isNotNull()
            }
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        with(impressionRequest) {
            assertThat(requestId).isEqualTo(response.requestId)
            assertThat(path).isEqualTo("layout-fetch-bulk-brand-tiles")
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(2)

        val responseBrandTilesByToken = response.brandTiles.associateBy { it.token }
        assertThat(brandImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isEqualTo(response.requestId)
            assertThat(impression.brandToken).isIn(brand1.token.id, brand2.token.id)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.dataFetchCandidateId).isEqualTo(responseBrandTilesByToken[impression.brandToken]?.impressionId)
        }
    }

    @Test
    fun `can call bulk brand tiles endpoint with brand container definition`() {
        val brand1 = testSetupHelper.createBrand(name = "Container Test Brand 1")
        val brand2 = testSetupHelper.createBrand(name = "Container Test Brand 2")

        val response = retailerUser.getBulkBrandTiles(
            brandTokens = setOf(brand1.token, brand2.token),
            brandSurfaceContainer = BrandSurfaceContainer.CATEGORY_BRAND_RESULTS_BRANDS,
            brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
        )
        with(response) {
            assertThat(requestId).isNotNull()
            assertThat(brandTiles.map { it.name }).containsExactly(
                "Container Test Brand 1",
                "Container Test Brand 2",
            )
            assertThat(brandTiles.map { it.impressionId }).doesNotContainNull()
        }

        val impressionRequest = impressionTester.getImpressionRequests()
        assertThat(impressionRequest).hasSize(1)
        assertThat(impressionRequest.single().requestId).isEqualTo(response.requestId)
        assertThat(impressionRequest.single().path).isEqualTo("layout-fetch-bulk-brand-tiles")

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(2)
        val responseImpressionIds = response.brandTiles.map { it.impressionId }
        assertThat(brandImpressions.map { it.dataFetchCandidateId }).containsExactlyInAnyOrderElementsOf(responseImpressionIds)
        assertThat(brandImpressions.map { it.brandToken }).containsExactlyInAnyOrder(brand1.token.id, brand2.token.id)
        assertThat(brandImpressions).allSatisfy { impression ->
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
        }
    }
}
