package com.faire.product_catalogs

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.toProductTileData
import com.faire.product.ProductBuilder
import com.faire.product_catalogs.test_rule.ProductCatalogConversionTestModule
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.Tile
import com.faire.proto.data.UpdateProductCatalogRequest
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test_scenario.ProductCatalogApiTestScenario
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOG_NAME = "Featured products"

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class ProductCatalogApiConversionTest {
    @MiskTestModule
    private val testModule = ProductCatalogConversionTestModule

    @Inject
    private lateinit var productCatalogTileAdaptor: FakeProductCatalogTileAdaptor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var testScenarioFactory: ProductCatalogApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var scenario: ProductCatalogApiTestScenario

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            true,
        )
    }

    @Test
    fun `web catalog preserves presentation and order through conversion`() {
        actionScopedRequestInformationProvider.asWebBrowser { assertConversion(isMobileApp = false) }
    }

    @Test
    fun `mobile catalog preserves presentation and order through conversion`() {
        actionScopedRequestInformationProvider.asRetailerMobileApp { assertConversion(isMobileApp = true) }
    }

    @Test
    fun `failed conversion after one success returns the whole legacy catalog and its impressions`() {
        val catalog = createCatalog()
        productCatalogTileAdaptor.adapt = { tile, _ ->
            if (tile.product!!.token == catalog.products.first().token) RenderableProductTile() else null
        }

        val response = scenario.retailerUserTester.getProductCatalog(catalog.token!!)
        val result = response.catalogs.single()

        with(result) {
            assertThat(productTiles.map { it.product!!.token }).containsExactlyElementsOf(catalog.products.map { it.token })
            assertThat(renderableProductTiles).isEmpty()
            assertThat(token).isEqualTo(catalog.token)
            assertThat(name).isEqualTo(catalog.name)
            assertThat(published).isEqualTo(catalog.published)
            assertThat(products.map { it.token }).containsExactlyElementsOf(catalog.products.map { it.token })
            assertThat(requestId).isEqualTo(response.requestId)
            assertThat(productTokenToImpressionIdMap).hasSize(catalog.products.size)
        }
        assertThat(impressionTester.getProductImpressions().associate { it.productToken to it.impressionId })
            .containsExactlyInAnyOrderEntriesOf(result.productTokenToImpressionIdMap)
    }

    @Test
    fun `empty catalog keeps its metadata and returns no tiles`() {
        val catalog = createCatalog(empty = true)

        val response = scenario.retailerUserTester.getProductCatalog(catalog.token!!)

        assertThat(response.catalogs.single()).isEqualTo(catalog.copy(requestId = response.requestId))
    }

    private fun assertConversion(isMobileApp: Boolean) {
        val catalog = createCatalog()
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            false,
        )
        val legacy = scenario.retailerUserTester.getProductCatalog(catalog.token!!).catalogs.single()
        val context = RenderableProductTileAdaptorContext(
            isMobileApp = isMobileApp,
            variant = Tile.ProductTileVariant.EVALUATE_TILE,
            responsiveVariant = null,
            brand = null,
        )
        val converted = legacy.productTiles.map { tile ->
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = tile.product!!.token),
            )
        }
        productCatalogTileAdaptor.adapt = { data, actualContext ->
            val expectedData = legacy.productTiles.single { it.product!!.token == data.product!!.token }
                .toProductTileData()
            assertThat(actualContext).isEqualTo(context)
            with(data) {
                assertThat(bestImage).isEqualTo(expectedData.bestImage)
                assertThat(imageOrientation).isEqualTo(expectedData.imageOrientation)
                assertThat(minOptionWholesalePrice).isEqualTo(expectedData.minOptionWholesalePrice)
                assertThat(quickAdd).isEqualTo(expectedData.quickAdd)
            }
            converted.single { it.metadata!!.productToken == data.product!!.token }
        }
        settingsMutator.writeSingleValue(
            ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_CATALOG_261124,
            true,
        )

        val response = scenario.retailerUserTester.getProductCatalog(catalog.token!!)

        assertThat(response.catalogs.single()).isEqualTo(
            legacy.copy(
                productTiles = listOf(),
                renderableProductTiles = converted,
                requestId = response.requestId,
                productTokenToImpressionIdMap = response.catalogs.single().productTokenToImpressionIdMap,
            ),
        )
    }

    private fun createCatalog(empty: Boolean = false): ProductCatalog {
        val products = if (empty) listOf() else List(2) { productBuilderProvider.get().build(scenario.brand) }
        return scenario.brandUserTester.createProductCatalog(
            UpdateProductCatalogRequest(
                catalog = ProductCatalog(name = CATALOG_NAME, published = true, products = products),
            ),
        ).catalogs.single()
    }
}
