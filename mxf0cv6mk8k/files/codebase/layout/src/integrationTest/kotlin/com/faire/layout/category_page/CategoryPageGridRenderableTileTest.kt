package com.faire.layout.category_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.events.ProductImpression
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.Tile
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATEGORY_PATH_IDENTIFIER = "women|apparel|outerwear"
private const val PRODUCT_COUNT = 3

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class CategoryPageGridRenderableTileTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var products: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        products = List(PRODUCT_COUNT) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                categories = listOf("women", "women|apparel", CATEGORY_PATH_IDENTIFIER),
            ).token
        }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CATEGORY_PATH_IDENTIFIER,
            results = products,
        )
    }

    @Test
    fun `web grid serves product with brand info tiles when the category experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)

        val tiles = actionScopedRequestInformationProvider.asWebBrowser { gridComponents() }.tiles()

        assertThat(tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactlyElementsOf(products.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNotNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    fun `app grid serves sdui product tiles when the category experiment is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)
        settingsMutator.writeSingleValue(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109, false)

        val tiles = actionScopedRequestInformationProvider.asRetailerMobileApp { gridComponents() }.tiles()

        assertThat(tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactlyElementsOf(products.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile?.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    fun `web grid serves renderable tiles when the category experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, true)

        val tiles = actionScopedRequestInformationProvider.asWebBrowser { gridComponents() }.tiles()

        assertRenderableTiles(tiles)
    }

    @Test
    fun `app grid serves renderable tiles when the category experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, true)

        val tiles = actionScopedRequestInformationProvider.asRetailerMobileApp { gridComponents() }.tiles()

        assertRenderableTiles(tiles)
    }

    @Test
    fun `web grid records the same product impressions and wrapper actions with the category experiment on and off`() {
        assertExperimentArmsRecordTheSameImpressions { request ->
            actionScopedRequestInformationProvider.asWebBrowser(block = request)
        }
    }

    @Test
    fun `app grid records the same product impressions and wrapper actions with the category experiment on and off`() {
        assertExperimentArmsRecordTheSameImpressions { request ->
            actionScopedRequestInformationProvider.asRetailerMobileApp(block = request)
        }
    }

    private fun assertExperimentArmsRecordTheSameImpressions(
        asClient: (() -> List<Component>) -> List<Component>,
    ) {
        impressionTester.clear()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, false)
        val controlComponents = asClient { gridComponents() }
        val controlImpressions = impressionTester.getProductImpressions()

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005, true)
        val treatmentComponents = asClient { gridComponents() }
        val treatmentImpressions = impressionTester.getProductImpressions()

        assertRenderableTiles(treatmentComponents.tiles())
        assertThat(controlImpressions.map { it.productToken }).containsExactlyElementsOf(products.map { it.id })
        assertThat(treatmentImpressions.map { it.comparableFields() })
            .containsExactlyElementsOf(controlImpressions.map { it.comparableFields() })
        assertThat(treatmentComponents.map { it.onView.withoutRequestScopedLogEvents() })
            .isEqualTo(controlComponents.map { it.onView.withoutRequestScopedLogEvents() })
        assertThat(treatmentComponents.map { it.onView.mapNotNull { action -> action.logEvent?.eventName } })
            .isEqualTo(controlComponents.map { it.onView.mapNotNull { action -> action.logEvent?.eventName } })
    }

    private fun assertRenderableTiles(tiles: List<Tile>) {
        assertThat(tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactlyElementsOf(products.map { it.id })
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
        assertThat(tiles.map { it.renderableProductTile?.metadata?.productToken })
            .containsExactlyElementsOf(products.map { it.id })
    }

    private fun ProductImpression.comparableFields(): List<Any?> {
        return listOf(
            productToken,
            path,
            position,
            badgesJson,
            promotedBy,
            containerName,
            imageToken,
            productSurfaceContainer,
            productContainerVariant,
        )
    }

    private fun List<Action>.withoutRequestScopedLogEvents(): List<Action> = filter { it.logEvent == null }

    private fun List<Component>.tiles(): List<Tile> = mapNotNull { it.tileWrapperComponent?.tile }

    private fun gridComponents(): List<Component> {
        val response = retailerUser.getSDUIFilteredComponents(
            pathIdentity = CATEGORY_PATH_IDENTIFIER,
            pageNumber = 1L,
            pageSize = 10L,
        )
        return response.layoutComponents!!.components.filter { it.tileWrapperComponent?.tile != null }
    }
}
