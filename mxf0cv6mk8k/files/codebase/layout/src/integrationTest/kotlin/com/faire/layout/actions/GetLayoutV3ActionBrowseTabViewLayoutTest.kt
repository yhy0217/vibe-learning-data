package com.faire.layout.actions

import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_261028
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.category.navigation.invalidateAllNavigationTreeCachesForTests
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.navigation.cards.CuratedNavigationSectionIds
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.Tile
import com.faire.proto.data.ViewLayout
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_H127_XP_261215
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_XP_261203
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.LocalizationSetting.SUPPORTED_LOCALES
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

private const val TOP_GRID_COMPONENT_NAME = "BrowseTabTopGridProducerRecommender"
private const val C1C2_COMPONENT_NAME = "BrowseTabC1C2ComponentsProducerRecommender"
private const val FEATURED_CATEGORY_COMPONENT_NAME = "BrowseTabFeaturedCategoryComponentsProducerRecommender"
private const val HOME_DECOR_PATH_IDENTIFIER = "home_living"
private const val PETS_PATH_IDENTIFIER = "pets"
private const val CUSTOM_PATH_IDENTIFIER = "custom"
private const val SHOP_ALL_LABEL = "Shop All"
private const val EXTRA_HOME_DECOR_SUBCATEGORIES = 4
private const val MAX_RENDERED_TILES = 6
private const val BRAND_UPDATE_IMAGE_URL = "https://images.com/brand-update-product"

@MiskTest(startService = true)
@DisableInjectorCache
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class GetLayoutV3ActionBrowseTabViewLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        for (position in 1..EXTRA_HOME_DECOR_SUBCATEGORIES) {
            testSetupHelper.createCategoryTreeNode(
                pathIdentifier = "$HOME_DECOR_PATH_IDENTIFIER|extra_$position",
                englishDisplayName = "Extra $position",
                parentNodePathIdentifier = HOME_DECOR_PATH_IDENTIFIER,
                treeLevel = 2,
                withLocaleKeysForLocalizedData = settings.get(SUPPORTED_LOCALES),
            )
        }
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `retailer user returns non null ViewLayout`() {
        val viewLayout = retailerUser.getBrowseTabSDUIViewLayout()
        assertThat(viewLayout).isNotNull()
    }

    @Test
    fun `top grid is included for a web client with no explicit device type override`() {
        val viewLayout = retailerUser.getBrowseTabSDUIViewLayout()

        assertThat(viewLayout.getComponentByName(TOP_GRID_COMPONENT_NAME)).isNotNull()
        assertThat(actionScopedRequestInformationProvider.get().isMobileApp).isFalse()
    }

    @Test
    fun `top grid is included when the App-OS override is explicitly empty`() {
        val viewLayout = retailerUser.getBrowseTabSDUIViewLayout(appOs = "")

        assertThat(viewLayout.getComponentByName(TOP_GRID_COMPONENT_NAME)).isNotNull()
    }

    @Test
    fun `treatment renders each C1 as a 3 column grid of category tiles`() {
        val c1Components = mobileBrowseTabC1Components()

        assertThat(c1Components.map { it.loggingData?.componentInstanceIdentifier })
            .contains(HOME_DECOR_PATH_IDENTIFIER, PETS_PATH_IDENTIFIER)
        assertThat(c1Components).allSatisfy {
            assertThat(it.carouselComponent).isNull()
            assertThat(it.gridComponent!!.columnLayout?.fixed?.numColumns).isEqualTo(3)
            assertThat(it.gridComponent!!.gridCtaButton).isNull()
        }
    }

    @Test
    fun `treatment caps a C1 with more than 5 subcategories at Shop all plus 5`() {
        val tiles = mobileBrowseTabC1Components().gridTiles(HOME_DECOR_PATH_IDENTIFIER)

        assertThat(tiles).hasSize(MAX_RENDERED_TILES)
        assertThat(tiles.first().label()).isEqualTo(SHOP_ALL_LABEL)
        assertThat(tiles.drop(1).map { it.label() }).doesNotContain(SHOP_ALL_LABEL)
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2, 3, 4, 5)
    }

    @Test
    fun `treatment renders Shop all plus every subcategory for a C1 with fewer than 5`() {
        val tiles = mobileBrowseTabC1Components().gridTiles(PETS_PATH_IDENTIFIER)

        assertThat(tiles.map { it.label() }).containsExactly(SHOP_ALL_LABEL, "Cats", "Dogs")
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2)
    }

    @Test
    fun `treatment renders square image tiles`() {
        val tiles = mobileBrowseTabC1Components().gridTiles(PETS_PATH_IDENTIFIER)

        assertThat(tiles).allSatisfy {
            assertThat(it.squareImageTile).isNotNull()
            assertThat(it.imageTile).isNull()
        }
    }

    @Test
    fun `treatment renders the featured sections as 3 column grids of category tiles`() {
        val sections = mobileBrowseTabComponents(FEATURED_CATEGORY_COMPONENT_NAME)

        assertThat(sections.map { it.loggingData?.componentInstanceIdentifier })
            .contains(CuratedNavigationSectionIds.BRAND_VALUES, CuratedNavigationSectionIds.FEATURED_BRANDS)
        assertThat(sections).allSatisfy { section ->
            val grid = section.gridComponent!!
            assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(3)
            assertThat(grid.gridCtaButton).isNull()
            assertThat(grid.tiles).isNotEmpty()
            assertThat(grid.tiles).allSatisfy {
                assertThat(it.visualNavTile).isNull()
                assertThat(it.imageTile != null || it.squareImageTile != null).isTrue()
            }
        }
    }

    @Test
    fun `control keeps each C1 as a capped grid with a header link and no Shop all`() {
        settingsMutator.writeSingleValue(MOBILE_BROWSE_TAB_REMOVAL_261008, false)

        val c1Components = mobileBrowseTabC1Components()
        val homeDecor = c1Components.single { it.loggingData?.componentInstanceIdentifier == HOME_DECOR_PATH_IDENTIFIER }

        val grid = homeDecor.gridComponent!!
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(2)
        assertThat(grid.tiles).hasSize(MAX_RENDERED_TILES)
        assertThat(grid.tiles).allMatch { it.visualNavTile != null }
        assertThat(grid.tiles.map { it.label() }).doesNotContain(SHOP_ALL_LABEL)
        assertThat(grid.gridCtaButton).isNotNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `top grid assigns the Custom hub setting on the Custom tile for retailers in treatment`(
        isDiscoverySpeedEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_XP_261203, isDiscoverySpeedEnabled)
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_H127_XP_261215, isDiscoverySpeedEnabled)
        createCustomHubNode()
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)

        val tiles = topGridTiles()

        assertThat(tiles.single { it.instanceIdentifier() == CUSTOM_PATH_IDENTIFIER }.assignedSettings())
            .contains(CUSTOM_HUB_261028.name)
        assertThat(tiles.filterNot { it.instanceIdentifier() == CUSTOM_PATH_IDENTIFIER })
            .allSatisfy { assertThat(it.assignedSettings()).doesNotContain(CUSTOM_HUB_261028.name) }
        assertThat(topGridComponent().onView).isEmpty()
        assertThat(topGridShowMoreAssignedSettings()).doesNotContain(CUSTOM_HUB_261028.name)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `top grid assigns the Custom hub setting on the tile in the Custom slot for retailers in control`(
        isDiscoverySpeedEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_XP_261203, isDiscoverySpeedEnabled)
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_H127_XP_261215, isDiscoverySpeedEnabled)
        createCustomHubNode()
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)
        val customSlot = topGridTiles().indexOfFirst { it.instanceIdentifier() == CUSTOM_PATH_IDENTIFIER }
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, false)

        val tiles = topGridTiles()
        val expectedSlot = minOf(customSlot, tiles.lastIndex)

        assertThat(customSlot).isNotNegative()
        assertThat(tiles.map { it.instanceIdentifier() }).doesNotContain(CUSTOM_PATH_IDENTIFIER)
        assertThat(tiles[expectedSlot].assignedSettings()).contains(CUSTOM_HUB_261028.name)
        assertThat(tiles.filterIndexed { index, _ -> index != expectedSlot })
            .allSatisfy { assertThat(it.assignedSettings()).doesNotContain(CUSTOM_HUB_261028.name) }
        assertThat(topGridComponent().onView).isEmpty()
        assertThat(topGridShowMoreAssignedSettings()).doesNotContain(CUSTOM_HUB_261028.name)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `top grid hides the Custom hub and does not send it for assignment when the entrypoints toggle is off`(
        isDiscoverySpeedEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_XP_261203, isDiscoverySpeedEnabled)
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_H127_XP_261215, isDiscoverySpeedEnabled)
        settingsMutator.writeSingleValue(CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123, false)
        createCustomHubNode()
        settingsMutator.writeSingleValue(CUSTOM_HUB_261028, true)

        val topGrid = mobileBrowseTabComponents(TOP_GRID_COMPONENT_NAME)

        assertThat(topGrid.flatMap { component -> component.onView.mapNotNull { it.assignSetting?.settingName } })
            .doesNotContain(CUSTOM_HUB_261028.name)
        assertThat(topGrid.mapNotNull { it.loggingData?.componentInstanceIdentifier })
            .doesNotContain(CUSTOM_PATH_IDENTIFIER)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `top grid shows the retailer's brand update on the Brand Updates tile`(isDiscoverySpeedEnabled: Boolean) {
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_XP_261203, isDiscoverySpeedEnabled)
        settingsMutator.writeSingleValue(DISCOVERY_SPEED_BUNDLE_H127_XP_261215, isDiscoverySpeedEnabled)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            images = listOf(
                Image(token = Token.generate<IMAGE>().id, url = BRAND_UPDATE_IMAGE_URL, type = Image.Type.HERO),
            ),
        )
        testSetupHelper.createRetailerBrandFollow(retailerToken = retailerUser.token, brandToken = brand.token)
        testSetupHelper.createRetailerBrandInsight(
            brandToken = brand.token,
            retailerToken = retailerUser.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = setOf(product.token))),
        )
        clock.advance(Duration.ofSeconds(1))

        val brandUpdatesTile = topGridTiles().single { it.instanceIdentifier() == BRAND_UPDATES_IDENTIFIER }

        with(brandUpdatesTile.visualNavTile!!) {
            assertThat(firstImageUrl).isEqualTo(BRAND_UPDATE_IMAGE_URL)
            assertThat(notificationBadgeText).isEqualTo("New")
        }
    }

    private fun createCustomHubNode() {
        val customNode = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = CUSTOM_PATH_IDENTIFIER,
            urlId = "Custom",
            englishDisplayName = "Custom",
            treeLevel = 1,
            withLocaleKeysForLocalizedData = settings.get(SUPPORTED_LOCALES),
        )
        testSetupHelper.createCategoryNavigationCriteria(
            name = "CUSTOM HUB",
            description = "browse tab tests",
            criteriaKey = NavigationCriteriaKey.CUSTOM_HUB_VISIBILITY,
            expectedValue = "true",
            isDefault = false,
            linkedCategoryTreeNodeTokens = listOf(customNode.token),
        )
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()
    }

    private fun topGridComponent(): Component = mobileBrowseTabComponents(TOP_GRID_COMPONENT_NAME).single()

    private fun topGridTiles(): List<Tile> = topGridComponent().gridComponent!!.tiles

    private fun topGridShowMoreAssignedSettings(): List<String> =
        topGridComponent().gridComponent!!.truncationBehaviour!!.expand!!.onClick
            .mapNotNull { it.assignSetting?.settingName }

    private fun Tile.instanceIdentifier(): String? = loggingData?.instanceIdentifier

    private fun Tile.assignedSettings(): List<String> = onView.mapNotNull { it.assignSetting?.settingName }

    private fun mobileBrowseTabC1Components(): List<Component> = mobileBrowseTabComponents(C1C2_COMPONENT_NAME)

    private fun mobileBrowseTabComponents(componentName: String): List<Component> {
        val viewLayout: ViewLayout = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getBrowseTabSDUIViewLayout()
        }
        return viewLayout.getComponentsByName(componentName)
    }

    private fun List<Component>.gridTiles(c1PathIdentifier: String): List<Tile> =
        single { it.loggingData?.componentInstanceIdentifier == c1PathIdentifier }.gridComponent!!.tiles

    private fun Tile.label(): String? =
        squareImageTile?.label ?: imageTile?.belowImageTitle?.text ?: visualNavTile?.title
}
