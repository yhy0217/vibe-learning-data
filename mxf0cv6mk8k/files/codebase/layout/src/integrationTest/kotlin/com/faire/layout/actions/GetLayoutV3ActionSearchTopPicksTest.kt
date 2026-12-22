package com.faire.layout.actions

import com.faire.catalogs.products.ProductEvent
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutSearchSuggestionSettings
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COMPONENT_NAME
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COUNT
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductImageTags
import com.faire.proto.data.Component
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.SearchPageStreamEvent
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS
import com.faire.proto.search.ContainerType
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val QUERY = "test"
private const val MAIN_GRID_SETTING = "TEST_MAIN_GRID_SETTING"
private const val IMAGE_WIDTH = 400L
private const val VERTICAL_IMAGE_HEIGHT = 500L
private const val SQUARE_IMAGE_HEIGHT = 400L
private val FILTER_KEYS = listOf("made_in:US")
private val PRIMARY_TILE_COMPONENT_NAME = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchTopPicksTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = ProductSearchPageTemplates()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `top picks render as a headed grid section above all results in every viewport`() {
        val topPicks = createProducts(TOP_PICKS_TILE_COUNT)
        val primary = createProducts(20)
        overrideSearchResults(topPicks = topPicks, primary = primary)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(response.layoutConfigsByViewport()).allSatisfy { configs ->
            val names = configs.map { components[it.componentIndex!!].loggingData?.componentName }
            assertThat(names.take(TOP_PICKS_TILE_COUNT + 2)).containsExactlyElementsOf(
                listOf(TOP_PICKS_HEADER_COMPONENT) +
                    List(TOP_PICKS_TILE_COUNT) { TOP_PICKS_TILE_COMPONENT_NAME } +
                    TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
            )
            assertThat(configs.tokensNamed(components, TOP_PICKS_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(topPicks.map { it.token.id })
            assertThat(configs.tokensNamed(components, PRIMARY_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(primary.map { it.token.id })
            assertThat(configs.widthsNamed(components, TOP_PICKS_TILE_COMPONENT_NAME))
                .isEqualTo(configs.widthsNamed(components, PRIMARY_TILE_COMPONENT_NAME))
        }
        assertThat(response.productTokens).containsExactlyElementsOf((topPicks + primary).map { it.token.id })

        assertThat(impressionTester.getImpressionRequests().single().productSurfaceContainers)
            .contains(SEARCH_PRODUCT_RESULTS_TOP_PICKS.name)
        val topPicksImpressions = impressionTester.getProductImpressions()
            .filter { it.productSurfaceContainer == SEARCH_PRODUCT_RESULTS_TOP_PICKS }
        assertThat(topPicksImpressions.map { it.productToken }).containsExactlyInAnyOrderElementsOf(topPicks.map { it.token.id })
    }

    @Test
    fun `primary slots never reuse top picks tiles when the primary grid is short`() {
        val topPicks = createProducts(TOP_PICKS_TILE_COUNT)
        val primary = createProducts(3)
        overrideSearchResults(topPicks = topPicks, primary = primary)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(response.layoutConfigsByViewport()).allSatisfy { configs ->
            assertThat(configs.tokensNamed(components, TOP_PICKS_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(topPicks.map { it.token.id })
            assertThat(configs.tokensNamed(components, PRIMARY_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(primary.map { it.token.id })
            assertThat(configs.map { it.componentIndex }).doesNotHaveDuplicates()
        }
    }

    @Test
    fun `top picks render when the primary grid is empty`() {
        val topPicks = createProducts(TOP_PICKS_TILE_COUNT)
        overrideSearchResults(topPicks = topPicks, primary = listOf())

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(response.layoutConfigsByViewport()).allSatisfy { configs ->
            assertThat(configs.tokensNamed(components, TOP_PICKS_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(topPicks.map { it.token.id })
        }
    }

    @Test
    fun `main grid settings are assigned on the first top picks tile when the primary grid is empty`() {
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf(MAIN_GRID_SETTING))
        overrideSearchResults(topPicks = createProducts(TOP_PICKS_TILE_COUNT), primary = listOf())

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.assignedSettingNames(TOP_PICKS_TILE_COMPONENT_NAME)).contains(MAIN_GRID_SETTING)
    }

    @Test
    fun `main grid settings are assigned on the first top picks tile and not on primary tiles when top picks render`() {
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf(MAIN_GRID_SETTING))
        overrideSearchResults(topPicks = createProducts(TOP_PICKS_TILE_COUNT), primary = createProducts(5))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.assignedSettingNames(TOP_PICKS_TILE_COMPONENT_NAME)).contains(MAIN_GRID_SETTING)
        assertThat(components.assignedSettingNames(PRIMARY_TILE_COMPONENT_NAME)).doesNotContain(MAIN_GRID_SETTING)
    }

    @Test
    fun `interactivity is split between six top picks and the primary grid`() {
        overrideSearchResults(topPicks = createProducts(6), primary = createProducts(5))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.interactivityFlagsNamed(TOP_PICKS_TILE_COMPONENT_NAME))
            .containsExactly(true, true, true, false, false, false)
        assertThat(components.interactivityFlagsNamed(PRIMARY_TILE_COMPONENT_NAME))
            .containsOnly(false)
    }

    @Test
    fun `interactivity is split between two top picks and the primary grid`() {
        overrideSearchResults(topPicks = createProducts(2), primary = createProducts(5))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.interactivityFlagsNamed(TOP_PICKS_TILE_COMPONENT_NAME))
            .containsExactly(true, true)
        assertThat(components.interactivityFlagsNamed(PRIMARY_TILE_COMPONENT_NAME))
            .containsExactly(true, false, false, false, false)
    }

    @Test
    fun `six top picks render in every viewport with primary tiles after them and no duplicate indexes`() {
        val topPicks = createProducts(6)
        val primary = createProducts(20)
        overrideSearchResults(topPicks = topPicks, primary = primary)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(response.layoutConfigsByViewport()).allSatisfy { configs ->
            assertThat(configs.tokensNamed(components, TOP_PICKS_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(topPicks.map { it.token.id })
            assertThat(configs.tokensNamed(components, PRIMARY_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(primary.map { it.token.id })
            assertThat(configs.map { it.componentIndex }).doesNotHaveDuplicates()
        }
    }

    @Test
    fun `no top picks section is rendered without top picks products`() {
        overrideSearchResults(topPicks = listOf(), primary = createProducts(5))

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        assertThat(response.layoutComponents!!.components.map { it.loggingData?.componentName }).doesNotContain(
            TOP_PICKS_HEADER_COMPONENT,
            TOP_PICKS_TILE_COMPONENT_NAME,
            TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
        )
        assertThat(impressionTester.getImpressionRequests().single().productSurfaceContainers)
            .doesNotContain(SEARCH_PRODUCT_RESULTS_TOP_PICKS.name)
    }

    @Test
    fun `unfiltered searches do not request top picks`() {
        overrideSearchResults(
            topPicks = createProducts(TOP_PICKS_TILE_COUNT),
            primary = createProducts(5),
            filterKeys = listOf(),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, pageNumber = 1L)

        assertThat(searchServiceClient.getPreviousSearchProductsSduiV2Request()!!.requestedContainers.map { it.type })
            .doesNotContain(ContainerType.TOP_PICKS)
        assertThat(response.layoutComponents!!.components.map { it.loggingData?.componentName }).doesNotContain(
            TOP_PICKS_HEADER_COMPONENT,
            TOP_PICKS_TILE_COMPONENT_NAME,
            TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
        )
    }

    @Test
    fun `streaming keeps the whole top picks section and the first 12 primary tiles in the first event`() {
        val topPicks = createProducts(TOP_PICKS_TILE_COUNT)
        val primary = createProducts(20)
        overrideSearchResults(topPicks = topPicks, primary = primary)

        val events = retailerUser.getSearchPageSDUIStream(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)
            .map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
            .mapNotNull { it.filteredComponents }

        assertThat(events).hasSize(2)
        val first = events.first()
        val remainder = events.last()
        val firstComponents = first.layoutComponents!!.components
        val remainderComponents = remainder.layoutComponents!!.components
        val allComponents = firstComponents + remainderComponents
        assertThat(first.layoutConfigsByViewport().zip(remainder.layoutConfigsByViewport())).allSatisfy { (firstConfigs, remainderConfigs) ->
            assertThat(firstConfigs.tokensNamed(firstComponents, TOP_PICKS_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(topPicks.map { it.token.id })
            assertThat(firstConfigs.tokensNamed(firstComponents, PRIMARY_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(primary.take(12).map { it.token.id })
            assertThat(remainderConfigs.tokensNamed(allComponents, PRIMARY_TILE_COMPONENT_NAME))
                .containsExactlyElementsOf(primary.drop(12).map { it.token.id })
        }
        assertThat(remainderComponents.map { it.loggingData?.componentName }).doesNotContain(
            TOP_PICKS_HEADER_COMPONENT,
            TOP_PICKS_TILE_COMPONENT_NAME,
            TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
        )
    }

    @Test
    fun `streaming splits interactivity between six top picks and the primary grid in the first event`() {
        overrideSearchResults(topPicks = createProducts(6), primary = createProducts(20))

        val events = retailerUser.getSearchPageSDUIStream(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)
            .map { gson.fromJson(it.data, SearchPageStreamEvent::class.java) }
            .mapNotNull { it.filteredComponents }

        val firstComponents = events.first().layoutComponents!!.components
        assertThat(firstComponents.interactivityFlagsNamed(TOP_PICKS_TILE_COMPONENT_NAME))
            .containsExactly(true, true, true, false, false, false)
        assertThat(firstComponents.interactivityFlagsNamed(PRIMARY_TILE_COMPONENT_NAME))
            .containsOnly(false)
    }

    @Test
    fun `top picks get vertical tiles and the main grid stays square when top picks win`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        overrideSearchResults(
            topPicks = createProducts(TOP_PICKS_TILE_COUNT, imageHeight = VERTICAL_IMAGE_HEIGHT),
            primary = createProducts(20, imageHeight = SQUARE_IMAGE_HEIGHT),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.aspectRatiosNamed(TOP_PICKS_TILE_COMPONENT_NAME))
            .hasSize(TOP_PICKS_TILE_COUNT)
            .containsOnly(RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT)
        assertThat(components.aspectRatiosNamed(PRIMARY_TILE_COMPONENT_NAME))
            .isNotEmpty()
            .containsOnly(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
    }

    @Test
    fun `main grid stays square when top picks win with square images even if the main grid is vertical`() {
        settingsMutator.writeSingleValue(LayoutSearchSuggestionSettings.VERTICAL_TILES_THRESHOLD_PERCENTAGE, 50.0)
        overrideSearchResults(
            topPicks = createProducts(TOP_PICKS_TILE_COUNT, imageHeight = SQUARE_IMAGE_HEIGHT),
            primary = createProducts(20, imageHeight = VERTICAL_IMAGE_HEIGHT),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(query = QUERY, filterKeys = FILTER_KEYS, pageNumber = 1L)

        val components = response.layoutComponents!!.components
        assertThat(components.aspectRatiosNamed(TOP_PICKS_TILE_COMPONENT_NAME))
            .containsOnly(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
        assertThat(components.aspectRatiosNamed(PRIMARY_TILE_COMPONENT_NAME))
            .isNotEmpty()
            .containsOnly(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
    }

    private fun createProducts(count: Int, imageHeight: Long? = null): List<ProductEvent> {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        return List(count) { index ->
            if (imageHeight == null) {
                testSetupHelper.createProductForBrand(brandToken = brand.token)
            } else {
                testSetupHelper.createProductForBrand(
                    brandToken = brand.token,
                    images = listOf(
                        testSetupHelper.createImage(
                            imagePath = "image_${imageHeight}_$index.jpg",
                            width = IMAGE_WIDTH,
                            height = imageHeight,
                            type = Image.Type.PRODUCT,
                            tags = listOf(ProductImageTags.DEFAULT_PRODUCT_IMAGE_TAG),
                        ),
                    ),
                )
            }
        }
    }

    private fun List<Component>.aspectRatiosNamed(
        componentName: String,
    ): List<RenderableProductTileMediaSection.MediaAspectRatio?> {
        return filter { it.loggingData?.componentName == componentName }
            .map { it.tileWrapperComponent?.tile?.renderableProductTile?.media?.aspectRatio }
    }

    private fun overrideSearchResults(
        topPicks: List<ProductEvent>,
        primary: List<ProductEvent>,
        filterKeys: List<String> = FILTER_KEYS,
    ) {
        searchServiceClient.overrideProductsForQuery(
            query = QUERY,
            filterKeys = filterKeys,
            productTokens = primary.map { it.token },
            productImpressionIds = primary.map { impressionsRecorder.generateImpressionId() },
            topPicksProducts = topPicks.map {
                TestQueryProduct(token = it.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )
    }

    private fun GetSearchPageSDUIFilteredComponentsResponse.layoutConfigsByViewport(): List<List<ResponsiveComponentLayoutConfig>> {
        val configs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        return listOf(configs.mobileAndAbove, configs.tabletAndAbove, configs.desktopAndAbove, configs.xLargeAndAbove)
    }

    private fun List<Component>.assignedSettingNames(componentName: String): List<String> {
        return filter { it.loggingData?.componentName == componentName }
            .flatMap { it.onView }
            .mapNotNull { it.assignSetting?.settingName }
    }

    private fun List<Component>.interactivityFlagsNamed(componentName: String): List<Boolean> {
        return filter { it.loggingData?.componentName == componentName }
            .map { it.isRequiredForInteractivity == true }
    }

    private fun List<ResponsiveComponentLayoutConfig>.widthsNamed(
        components: List<Component>,
        componentName: String,
    ): Set<Float?> {
        return filter { components[it.componentIndex!!].loggingData?.componentName == componentName }
            .mapToSet { it.componentWidth }
    }

    private fun List<ResponsiveComponentLayoutConfig>.tokensNamed(
        components: List<Component>,
        componentName: String,
    ): List<String> {
        return mapNotNull { config ->
            components[config.componentIndex!!]
                .takeIf { it.loggingData?.componentName == componentName }
                ?.tileWrapperComponent?.tile?.renderableProductTile?.metadata?.productToken
        }
    }
}
