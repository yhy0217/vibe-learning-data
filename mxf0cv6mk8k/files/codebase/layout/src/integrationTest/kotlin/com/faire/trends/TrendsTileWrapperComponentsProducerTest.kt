package com.faire.trends

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TREND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.TRENDS_DETAILS_PAGE_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.settings.SettingsMutator
import com.faire.trends.producers.TrendsLeanProductTilesProducer
import com.faire.trends.producers.TrendsTileWrapperComponentsProducer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRENDS)
@MiskTest(startService = true)
internal class TrendsTileWrapperComponentsProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var trendsTileWrapperComponentsProducer: TrendsTileWrapperComponentsProducer

    @Inject
    private lateinit var trendsLeanProductTilesProducer: TrendsLeanProductTilesProducer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var product2: ProductEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()

        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
        product2 = testSetupHelper.createProductForBrand(brand.token)
    }

    @Test
    fun `produces tile wrapper components for trend details page`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val leanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(product.token, product2.token),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                leanProductTilesWithBrands,
                "request-123",
            )
        }

        assertThat(components).hasSize(2)
        validateTileWrapperComponent(components[0], product.token.toString(), 0, TRENDS_DETAILS_PAGE_GRID)
        validateTileWrapperComponent(components[1], product2.token.toString(), 1, TRENDS_DETAILS_PAGE_GRID)
    }

    @Test
    fun `handles empty lean product tiles`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val emptyLeanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                emptyLeanProductTilesWithBrands,
                "request-123",
            )
        }

        assertThat(components).isEmpty()
    }

    @Test
    fun `component structure is correct for trends details page`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val leanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(product.token),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                leanProductTilesWithBrands,
                "request-123",
            )
        }

        val component = components.first()

        with(component) {
            assertThat(loggingData).isNotNull()
            assertThat(loggingData!!.componentName).isEqualTo(TRENDS_DETAILS_PAGE_GRID)
            assertThat(loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
            assertThat(loggingData!!.requestId).isEqualTo("request-123")
            assertThat(loggingData!!.componentContainerDefinition).isNotNull()

            assertThat(tileWrapperComponent).isNotNull()
            assertThat(tileWrapperComponent!!.tile).isNotNull()

            val tile = tileWrapperComponent!!.tile!!
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
            assertThat(tile.productTile!!.product).isNotNull()
            assertThat(tile.productTile!!.brandInfo).isNotNull()

            assertThat(tile.onClick).hasSize(1)
            assertThat(tile.onClick[0].navigate).isNotNull()
            assertThat(tile.onClick[0].navigate!!.link).contains("product")
            assertThat(tile.onClick[0].navigate!!.link).contains(product.token.toString())

            assertThat(tile.loggingData).isNotNull()
            assertThat(tile.loggingData!!.instanceIdentifier).isEqualTo(product.token.toString())
            assertThat(tile.loggingData!!.tilePosition).isEqualTo(0)
        }
    }

    @Test
    fun `navigation links are correctly set`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val leanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(product.token, product2.token),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                leanProductTilesWithBrands,
                "request-123",
            )
        }

        for ((index, component) in components.withIndex()) {
            val tile = component.tileWrapperComponent!!.tile!!
            val expectedProductToken = if (index == 0) product.token.toString() else product2.token.toString()

            assertThat(tile.onClick).isEqualTo(
                listOf(
                    Action(
                        navigate = NavigateAction(
                            link = "/product/$expectedProductToken",
                        ),
                    ),
                ),
            )
        }
    }

    @Test
    fun `test signUp query param for logged out users`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = null,
            trendToken = Token.generate<TREND>(),
        )

        val leanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(product.token),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                leanProductTilesWithBrands,
                "request-123",
            )
        }

        assertThat(components).hasSize(1)
        val tile = components.first().tileWrapperComponent!!.tile!!
        val navigationLink = tile.onClick.first().navigate!!.link

        assertThat(navigationLink).contains("signUp=product")
    }

    @Test
    fun `test signUp query param not added for logged in users`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val leanProductTilesWithBrands = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(product.token),
                "request-123",
            )
        }

        val components = retailerUser.inSession {
            trendsTileWrapperComponentsProducer.produces(
                inputRequest,
                leanProductTilesWithBrands,
                "request-123",
            )
        }

        assertThat(components).hasSize(1)
        val tile = components.first().tileWrapperComponent!!.tile!!
        val navigationLink = tile.onClick.first().navigate!!.link

        assertThat(navigationLink).doesNotContain("signUp")
    }

    @Test
    fun `serves legacy sdui product tiles when the category experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)

        val tiles = produceTiles()

        assertThat(tiles).hasSize(2)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    fun `serves renderable tiles with the same wrapper actions when the category experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)
        val controlTiles = produceTiles()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, true)
        val treatmentTiles = produceTiles()

        assertThat(controlTiles).hasSize(2)
        assertThat(treatmentTiles).hasSize(2)
        assertThat(treatmentTiles.map { it.loggingData })
            .containsExactlyElementsOf(controlTiles.map { it.loggingData })
        assertThat(treatmentTiles.map { it.onClick })
            .containsExactlyElementsOf(controlTiles.map { it.onClick })
        assertThat(treatmentTiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile).isNotNull()
        }
    }

    @Test
    fun `serves legacy sdui product tiles to logged-out visitors when the logged-out trends flag is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201, false)

        val tiles = produceLoggedOutTiles()

        assertThat(tiles).hasSize(2)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    fun `serves logged-out renderable tiles with the same wrapper actions when the logged-out trends flag is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201, false)
        val controlTiles = produceLoggedOutTiles()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201, true)
        val treatmentTiles = produceLoggedOutTiles()

        assertThat(treatmentTiles).hasSize(2)
        assertThat(treatmentTiles.map { it.loggingData })
            .containsExactlyElementsOf(controlTiles.map { it.loggingData })
        assertThat(treatmentTiles.map { it.onClick })
            .containsExactlyElementsOf(controlTiles.map { it.onClick })
        assertThat(treatmentTiles.map { it.onClick.single().navigate!!.link }).allSatisfy { link ->
            assertThat(link).contains("signUp=product")
        }
        assertThat(treatmentTiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile).isNotNull()
        }
    }

    @Test
    fun `signed-in retailers ignore the logged-out trends flag`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201, true)

        val tiles = produceTiles()

        assertThat(tiles).hasSize(2)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    private fun produceTiles(): List<Tile> = retailerUser.inSession {
        produceTileComponents(retailerToken = retailerUser.token)
    }.map { it.tileWrapperComponent!!.tile!! }

    private fun produceLoggedOutTiles(): List<Tile> = anonymousUserTesterFactory.create().inSession {
        produceTileComponents(retailerToken = null)
    }.map { it.tileWrapperComponent!!.tile!! }

    private fun produceTileComponents(retailerToken: Token<RETAILER>?): List<Component> {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerToken,
            trendToken = Token.generate<TREND>(),
        )
        val leanProductTilesWithBrands = trendsLeanProductTilesProducer.produces(
            inputRequest,
            listOf(product.token, product2.token),
            "request-123",
        )
        return trendsTileWrapperComponentsProducer.produces(
            inputRequest,
            leanProductTilesWithBrands,
            "request-123",
        )
    }

    private fun validateTileWrapperComponent(
        component: Component,
        expectedProductToken: String,
        expectedPosition: Int,
        expectedComponentName: String,
    ) {
        with(component) {
            assertThat(loggingData).isNotNull()
            assertThat(loggingData!!.componentName).isEqualTo(expectedComponentName)
            assertThat(loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")

            assertThat(tileWrapperComponent).isNotNull()
            val tile = tileWrapperComponent!!.tile!!

            assertThat(tile.productTile).isNotNull()
            assertThat(tile.productTile!!.product!!.product!!.token.toString()).isEqualTo(expectedProductToken)
            assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)

            assertThat(tile.loggingData).isNotNull()
            assertThat(tile.loggingData!!.instanceIdentifier).isEqualTo(expectedProductToken)
            assertThat(tile.loggingData!!.tilePosition).isEqualTo(expectedPosition)

            assertThat(tile.onClick).hasSize(1)
            val navigateAction = tile.onClick[0].navigate!!
            assertThat(navigateAction.link).contains("product")
            assertThat(navigateAction.link).contains(expectedProductToken)
        }
    }
}
