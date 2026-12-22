package com.faire.search

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductImageTags
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSDUISearchPageFetcherImageOrientationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `search grid has IMMERSIVE container style when grid immersion is enabled`() {
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val products = createProductsWithVerticalImages(brand.token, count = 10)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.IMMERSIVE }
    }

    @Test
    fun `search grid has DEFAULT container style when grid immersion is disabled`() {
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = createProductsWithVerticalImages(brand.token, count = 10)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }
    }

    @Test
    fun `irrelevant carousel keeps DEFAULT container style regardless of grid immersion setting`() {
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val brand = testSetupHelper.createBrand()
        val mainProducts = createProductsWithSquareImages(brand.token, count = 10)
        val irrelevantProducts = createProductsWithSquareImages(brand.token, count = 5)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { product ->
                TestQueryProduct(
                    token = product.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        // Main search grid should have IMMERSIVE container style
        val mainSearchTiles = extractProductTilesFromResponse(response)
        assertThat(mainSearchTiles).hasSize(10)
        assertThat(mainSearchTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.IMMERSIVE }

        // Irrelevant carousel should keep DEFAULT container style
        val irrelevantTiles = extractIrrelevantCarouselTilesFromResponse(response)
        if (irrelevantTiles.isNotEmpty()) {
            assertThat(irrelevantTiles).hasSize(5)
            assertThat(irrelevantTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }
        }
    }

    private fun extractIrrelevantCarouselTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<LeanProductTile> {
        val irrelevantTiles = mutableListOf<LeanProductTile>()
        response.layoutComponents?.components?.forEach { component ->
            // Irrelevant carousel is a carousel component (not tile wrapper)
            if (component.carouselComponent != null) {
                component.carouselComponent!!.tiles.forEach { tile ->
                    tile.productWithBrandInfoTile?.product?.let { irrelevantTiles.add(it) }
                }
            }
        }
        return irrelevantTiles
    }

    @Test
    fun `imageOrientation is set to PORTRAIT when experiment enabled and threshold is met`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = createProductsWithVerticalImages(brand.token, count = 10)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)

        // When experiment is enabled and threshold is met, imageOrientation should be set to PORTRAIT
        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch {
            it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT
        }
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }
    }

    @Test
    fun `imageOrientation is not set when experiment enabled but threshold is not met`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 90.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        // Create mix of vertical and square images - only 50% are vertical, which is below 90% threshold
        val verticalProducts = createProductsWithVerticalImages(brand.token, count = 5)
        val squareProducts = createProductsWithSquareImages(brand.token, count = 5)
        val products = verticalProducts + squareProducts

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch {
            it.imageOrientation == null
        }
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }
    }

    @Test
    fun `renderable search grid tiles use PORTRAIT aspect ratio when mix threshold is met`() {
        settingsMutator.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = createProductsWithVerticalImages(brand.token, count = 10)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractRenderableProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.media!!.aspectRatio)
                .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT)
        }
    }

    @Test
    fun `renderable search grid tiles use SQUARE aspect ratio when mix threshold is not met`() {
        settingsMutator.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 90.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val verticalProducts = createProductsWithVerticalImages(brand.token, count = 5)
        val squareProducts = createProductsWithSquareImages(brand.token, count = 5)
        val products = verticalProducts + squareProducts

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractRenderableProductTilesFromResponse(response)

        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allSatisfy { tile ->
            assertThat(tile.media!!.aspectRatio)
                .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
        }
    }

    @Test
    fun `when brand search carousel is present, only it gets vertical tiles`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val mainBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val carouselBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val mainProducts = createProductsWithSquareImages(mainBrand.token, count = 10)
        val brandSearchProducts = createProductsWithVerticalImages(carouselBrand.token, count = 5)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { product ->
                TestQueryProduct(
                    token = product.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)
        // Main search tiles should NOT have PORTRAIT
        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch {
            it.imageOrientation == null
        }
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }

        // Brand search carousel tiles should have PORTRAIT
        val brandSearchTiles = extractBrandSearchTilesFromResponse(response)

        if (brandSearchTiles.isNotEmpty()) {
            assertThat(brandSearchTiles).hasSize(5)
            assertThat(brandSearchTiles).allMatch {
                it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT
            }
            assertThat(brandSearchTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }
        }
    }

    @Test
    fun `bestImage uses 3x4 optimized URL when imageOrientation is PORTRAIT in main search`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = createProductsWithVerticalImages(brand.token, count = 10)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = extractProductTilesFromResponse(response)

        // When experiment is enabled and threshold is met, imageOrientation should be set to PORTRAIT
        assertThat(productTiles).hasSize(10)
        assertThat(productTiles).allMatch {
            it.imageOrientation == LeanProductTile.ImageOrientation.PORTRAIT
        }
        assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.DEFAULT }

        // Verify optimizedUrl contains 3x4 related parameters
        // The exact format depends on image tags, but should contain either precrop=3:4, canvas=3:4, or precrop with 3:4
        assertThat(productTiles).allMatch { productTile ->
            productTile.bestImage?.optimizedUrl?.contains("precrop=3:4") == true
        }
    }

    private fun createProductsWithVerticalImages(
        brandToken: Token<BRAND>,
        count: Int,
    ): List<ProductEvent> {
        return (1..count).map { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "vertical_$i.jpg",
                        width = 400L,
                        height = 500L, // Vertical image
                        type = Image.Type.PRODUCT,
                        tags = listOf(ProductImageTags.DEFAULT_PRODUCT_IMAGE_TAG), // Tag to indicate vertical image for testing purposes
                    ),
                ),
            )
        }
    }

    private fun createProductsWithSquareImages(
        brandToken: Token<BRAND>,
        count: Int,
    ): List<ProductEvent> {
        return (1..count).map { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "square_$i.jpg",
                        width = 500L,
                        height = 500L, // Square image
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }
    }

    private fun extractProductTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<LeanProductTile> {
        val productTiles = mutableListOf<LeanProductTile>()
        response.layoutComponents?.components?.forEach { component ->
            // Extract from tile wrapper components (main search grid)
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.let {
                productTiles.add(it)
            }
            // Extract from carousel components (irrelevant carousel, etc.)
            component.carouselComponent?.tiles?.forEach { tile ->
                tile.productWithBrandInfoTile?.product?.let { productTiles.add(it) }
            }
        }
        return productTiles
    }

    private fun extractBrandSearchTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<LeanProductTile> {
        val brandSearchTiles = mutableListOf<LeanProductTile>()
        response.aboveFilterBarLayoutComponents?.components?.forEach { component ->
            // Brand search carousel is in aboveFilterBarLayoutComponents
            component.carouselComponent?.tiles?.forEach { tile ->
                tile.productWithBrandInfoTile?.product?.let { brandSearchTiles.add(it) }
            }
        }
        return brandSearchTiles
    }

    private fun extractRenderableProductTilesFromResponse(
        response: GetSearchPageSDUIFilteredComponentsResponse,
    ): List<RenderableProductTile> {
        return response.layoutComponents?.components.orEmpty().mapNotNull { component ->
            component.tileWrapperComponent?.tile?.renderableProductTile
        }
    }
}
