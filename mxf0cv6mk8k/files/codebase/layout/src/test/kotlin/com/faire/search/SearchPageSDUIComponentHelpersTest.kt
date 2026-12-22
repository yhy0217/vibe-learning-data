package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MOBILE_BRAND_SEARCH_HEADER_COMPONENT
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.Radius
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SDUIText
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.slate.foundations.Color
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.BOTTOM
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.IRRELEVANCE_CAROUSEL_COMPONENT_NAME
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.TOP
import com.faire.search.producers.SearchRefinementCardsProducer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUIComponentHelpersTest {

    private val mockNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockUrlFactory = mockk<UrlFactory>()
    private val mockEnv = mockk<Env>()
    private val mockSettings = mockk<Settings>(relaxed = true)
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockRetailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true)
    private val mockFindSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true)
    private val mockRenderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>(relaxed = true)

    private lateinit var helper: SearchPageSDUIComponentHelpers

    @BeforeEach
    fun setUp() {
        // Mock navigation resolver
        every { mockNavigationLinkResolver.resolveLink(any()) } answers {
            val arg = firstArg<Any>()
            when (arg) {
                is HttpUrl -> arg.toString()
                is String -> arg
                else -> arg.toString()
            }
        }

        // Mock request information provider - default to non-mobile
        every { mockRequestInformationProvider.getIfInScope() } returns null
        every { mockSessionDataProvider.get() } returns null

        // Mock settings - default to false for renderable tile setting
        every {
            mockRenderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                any(),
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708,
            )
        } returns null
        every {
            mockSettings.get(any<RetailerSessionData>(), ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925)
        } returns false
        // Mock URL factory for product pages
        every { mockUrlFactory.productPage(any(), any()) } returns "https://faire.com/product/test".toHttpUrl()
        every {
            mockStringTranslator.get("layout.server_driven_ui.irrelevant_products_carousel.title.v3")
        } returns "Explore beyond your search"
        // Mock ComponentContainerDefinitionConverter
        mockkObject(ComponentContainerDefinitionConverter)
        every {
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(any())
        } returns null

        every { mockFindSimilarTilePostProcessor.applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }

        helper = buildHelper(isDualWriteEnabled = false)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Nested
    @TagProductArea(ProductArea.SEARCH)
    internal inner class BuildProductTileComponentsTest {

        @Test
        fun `per-tile settingsToAssignOnView are converted to onView AssignSettingActions on tiles`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)

            val tile1 = createLeanProductTile(
                productToken = "p_product1",
                brandToken = brandToken,
                settingsToAssignOnView = listOf("TEST_SETTING_A", "TEST_SETTING_B"),
            )
            val tile2 = createLeanProductTile(
                productToken = "p_product2",
                brandToken = brandToken,
                settingsToAssignOnView = listOf("TEST_SETTING_C"),
            )
            val tile3 = createLeanProductTile(
                productToken = "p_product3",
                brandToken = brandToken,
                settingsToAssignOnView = listOf(),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile1, tile2, tile3),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 2,
                settingsToAssignOnFirstProductView = setOf(),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
            )

            assertThat(components).hasSize(3)

            // Per-tile settings are now on the Tile's onView (handled by SDUIProductTileFactory)
            // First tile should have exactly TEST_SETTING_A, TEST_SETTING_B
            val firstTileSettings = components[0].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(firstTileSettings).containsExactlyInAnyOrder("TEST_SETTING_A", "TEST_SETTING_B")

            // Second tile should have exactly TEST_SETTING_C
            val secondTileSettings = components[1].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(secondTileSettings).containsExactlyInAnyOrder("TEST_SETTING_C")

            // Third tile should have no settings
            val thirdTileSettings = components[2].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(thirdTileSettings).isEmpty()
        }

        @Test
        fun `per-tile settings on tile and page-level settings on component for first tile`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)

            val tile = createLeanProductTile(
                productToken = "p_product1",
                brandToken = brandToken,
                settingsToAssignOnView = listOf("PER_TILE_SETTING"),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 1,
                settingsToAssignOnFirstProductView = setOf("FIRST_PRODUCT_SETTING_1", "FIRST_PRODUCT_SETTING_2"),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
            )

            assertThat(components).hasSize(1)

            // Per-tile settings are on the Tile's onView
            val tileSettings = components[0].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(tileSettings).containsExactlyInAnyOrder("PER_TILE_SETTING")

            // Page-level settings are on the Component's onView
            val componentSettings = components[0].onView.mapNotNull { it.assignSetting?.settingName }
            assertThat(componentSettings).containsExactlyInAnyOrder(
                "FIRST_PRODUCT_SETTING_1",
                "FIRST_PRODUCT_SETTING_2",
            )
        }

        @Test
        fun `toAssignSettingActions applies viewports only for settings listed in viewportsBySettingName`() {
            val actions = setOf("SETTING_A", "SETTING_B").toAssignSettingActions(
                viewportsBySettingName = mapOf("SETTING_A" to listOf(WebClientSize.XLARGE_DESKTOP)),
            )

            val gatedSettingAction = actions.single { it.assignSetting!!.settingName == "SETTING_A" }
            assertThat(gatedSettingAction.assignSetting!!.viewports)
                .containsExactly(WebClientSize.XLARGE_DESKTOP)

            val ungatedSettingAction = actions.single { it.assignSetting!!.settingName == "SETTING_B" }
            assertThat(ungatedSettingAction.assignSetting!!.viewports).isEmpty()
        }

        @Test
        fun `settingsToAssignOnFirstProductView only applies to first tile when startIndex is 0`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)

            val tile1 = createLeanProductTile(
                productToken = "p_product1",
                brandToken = brandToken,
                settingsToAssignOnView = listOf(),
            )
            val tile2 = createLeanProductTile(
                productToken = "p_product2",
                brandToken = brandToken,
                settingsToAssignOnView = listOf(),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile1, tile2),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 2,
                settingsToAssignOnFirstProductView = setOf("FIRST_ONLY_SETTING"),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
            )

            assertThat(components).hasSize(2)

            // First component should have exactly the setting
            val firstComponentSettings = components[0].onView.mapNotNull { it.assignSetting?.settingName }
            assertThat(firstComponentSettings).containsExactlyInAnyOrder("FIRST_ONLY_SETTING")

            // Second component should have no settings
            val secondComponentSettings = components[1].onView.mapNotNull { it.assignSetting?.settingName }
            assertThat(secondComponentSettings).isEmpty()
        }

        @Test
        fun `settingsToAssignOnFirstProductView does not apply when startIndex is greater than 0`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)

            val tile = createLeanProductTile(
                productToken = "p_product1",
                brandToken = brandToken,
                settingsToAssignOnView = listOf(),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 1,
                settingsToAssignOnFirstProductView = setOf("FIRST_ONLY_SETTING"),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 10, // Not the first page
                isFirstPage = false,
            )

            assertThat(components).hasSize(1)

            // Component should have no settings since startIndex > 0
            val settings = components[0].onView.mapNotNull { it.assignSetting?.settingName }
            assertThat(settings).isEmpty()
        }

        @Test
        fun `settingsToAssignOnView are passed through to tile onView`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)

            // Note: deduplication is now handled by SDUIProductTileFactory if needed
            val tile = createLeanProductTile(
                productToken = "p_product1",
                brandToken = brandToken,
                settingsToAssignOnView = listOf("SETTING_A", "SETTING_B"),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 1,
                settingsToAssignOnFirstProductView = setOf(),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
            )

            assertThat(components).hasSize(1)

            // Per-tile settings are on the Tile's onView
            val tileSettings = components[0].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(tileSettings).containsExactlyInAnyOrder("SETTING_A", "SETTING_B")
        }

        @Test
        fun `component onView includes logging action and tile onView includes per-tile settings`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)
            val productToken = "p_product1"

            val tile = createLeanProductTile(
                productToken = productToken,
                brandToken = brandToken,
                settingsToAssignOnView = listOf("TEST_SETTING"),
            )

            val requestId = "test-request-id"
            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 1,
                settingsToAssignOnFirstProductView = setOf(),
                requestId = requestId,
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
            )

            assertThat(components).hasSize(1)

            // Component onView should have logging action
            val componentOnViewActions = components[0].onView
            val loggingAction = componentOnViewActions.firstOrNull { it.logEvent != null }
            assertThat(loggingAction).isNotNull()
            assertThat(loggingAction!!.logEvent!!.eventName).isEqualTo("search-product_batch-view")
            assertThat(loggingAction.logEvent!!.parameters).containsExactlyInAnyOrder(requestId, productToken)
            assertThat(components[0].loggingData!!.componentName)
                .isEqualTo(ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)

            // Per-tile settings are on the Tile's onView
            val tileSettings = components[0].tileWrapperComponent!!.tile!!.onView
                .mapNotNull { it.assignSetting?.settingName }
            assertThat(tileSettings).containsExactlyInAnyOrder("TEST_SETTING")
        }

        @Test
        fun `uses provided component name and batch view event name`() {
            val brandToken = "br_test123".toToken<BRAND>()
            val brand = createBrand(brandToken)
            val productToken = "p_product1"

            val tile = createLeanProductTile(
                productToken = productToken,
                brandToken = brandToken,
                settingsToAssignOnView = listOf(),
            )

            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = listOf(tile),
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 1,
                settingsToAssignOnFirstProductView = setOf(),
                requestId = "test-request-id",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                startIndex = 0,
                isFirstPage = true,
                componentName = "BRAND_PAGE_NEW_ARRIVALS_PRODUCTS",
                productBatchViewEventName = "brands-product_batch-view",
            )

            assertThat(components).hasSize(1)
            assertThat(components[0].loggingData!!.componentName).isEqualTo("BRAND_PAGE_NEW_ARRIVALS_PRODUCTS")
            val loggingAction = components[0].onView.firstOrNull { it.logEvent != null }
            assertThat(loggingAction!!.logEvent!!.eventName).isEqualTo("brands-product_batch-view")
        }
    }

    private fun stubSlateCarouselSetting(isEnabled: Boolean) {
        every { mockSessionDataProvider.get() } returns mockk<RetailerSessionData>(relaxed = true)
        every { mockSettings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns isEnabled
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent uses expected title string`() {
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
        )

        assertThat(component.carouselComponent!!.title!!.text).isEqualTo("Explore beyond your search")
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent uses CONDENSED tile variant`() {
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
        )

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).isNotEmpty()
        for (tile in tiles) {
            assertThat(tile.productTile?.variant).isEqualTo(Tile.ProductTileVariant.CONDENSED)
        }
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent uses correct tiles per slide`() {
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
        )

        val responsiveTilesPerSlide = component.carouselComponent!!.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide!!
        assertThat(responsiveTilesPerSlide.mobileAndAbove).isEqualTo(2.1f)
        assertThat(responsiveTilesPerSlide.tabletAndAbove).isEqualTo(5.1f)
        assertThat(responsiveTilesPerSlide.desktopAndAbove).isEqualTo(6f)
        assertThat(responsiveTilesPerSlide.xLargeAndAbove).isEqualTo(8f)
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent tile onClick includes logging action with requestId productToken and position`() {
        val brandToken = "brand_test".toToken<BRAND>()
        val productToken1 = "product_1"
        val productToken2 = "product_2"
        val requestId = "request-id"
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(
                createLeanProductTile(productToken1, brandToken),
                createLeanProductTile(productToken2, brandToken),
            ),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = requestId,
        )

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).hasSize(2)

        val logEvent1 = tiles[0].onClick.first { it.logEvent != null }.logEvent!!
        assertThat(logEvent1.eventName).isEqualTo("search-irrelevance_carousel-action_category_click")
        assertThat(logEvent1.parameters).containsExactly(requestId, productToken1, "0")

        val logEvent2 = tiles[1].onClick.first { it.logEvent != null }.logEvent!!
        assertThat(logEvent2.eventName).isEqualTo("search-irrelevance_carousel-action_category_click")
        assertThat(logEvent2.parameters).containsExactly(requestId, productToken2, "1")
    }

    @Test
    fun `buildMobileBrandSearchHeaderComponent returns legacy header when disabled`() {
        every {
            mockStringTranslator.get("layout.server_driven_ui.brand_search.brands_related_to_search.text")
        } returns "Brands related to your search"

        val component = helper.buildMobileBrandSearchHeaderComponent(
            requestId = "request-id",
            isGridImmersionEnabled = false,
        )

        assertThat(component.headerCommunityComponent).isNull()
        assertThat(component.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
        assertThat(component.style!!.horizontalSpacing).isNull()
        assertThat(component.loggingData!!.componentType).isEqualTo(HeaderComponent::class.jvmName)
        with(component.headerComponent!!) {
            assertThat(title!!.text).isEqualTo("Brands related to your search")
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(titleElement!!.slateTextSegments.single().content).isEqualTo("Brands related to your search")
        }
    }

    @Test
    fun `buildMobileBrandSearchHeaderComponent uses header community component when enabled`() {
        enableHeaderCommunityComponent()
        every {
            mockStringTranslator.get("layout.server_driven_ui.brand_search.brands_related_to_search.text")
        } returns "Brands related to your search"

        val component = helper.buildMobileBrandSearchHeaderComponent(
            requestId = "request-id",
            isGridImmersionEnabled = true,
        )

        assertThat(component.headerComponent).isNull()
        assertThat(component.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
        with(component.style!!) {
            assertThat(topSpacing).isEqualTo(Spacing.XS)
            assertThat(bottomSpacing).isEqualTo(Spacing.XS)
            assertThat(horizontalSpacing).isEqualTo(Spacing.R)
        }
        with(component.loggingData!!) {
            assertThat(componentType).isEqualTo(HeaderCommunityComponent::class.jvmName)
            assertThat(componentName).isEqualTo(MOBILE_BRAND_SEARCH_HEADER_COMPONENT)
            assertThat(requestId).isEqualTo("request-id")
        }
        with(component.headerCommunityComponent!!.text!!.title!!.slateTextSegments.single()) {
            assertThat(content).isEqualTo("Brands related to your search")
            assertThat(type).isEqualTo(TextStyleType.SUBHEADING)
            assertThat(decorators).containsExactly(TextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `carousel SquareImageTile captions use PARAGRAPH style`() {
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns "https://faire.com".toHttpUrl()

        val card = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Candles",
            refinementQuery = "candles",
            image = Image(url = "https://cdn.faire.com/test.jpg", width = 100, height = 100),
            kind = NARROWING,
        )
        val component = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(card),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = "candles",
            isFramedByDividers = false,
        )

        val tile = component.carouselComponent!!.tiles.first()
        assertThat(tile.squareImageTile!!.textLabel!!.slateTextSegments.single().type)
            .isEqualTo(TextStyleType.PARAGRAPH)
    }

    @Test
    fun `carousel tile belowImageTitleText bolds the part of the label that does not match the query`() {
        val text = buildBelowImageTitleText(displayText = "ceramic peanut", query = "peanut")

        assertThat(text.slateTextSegments.map { it.content }).containsExactly("ceramic ", "peanut")
        assertThat(text.slateTextSegments[0].decorators).containsExactly(TextDecorator.EMPHASIS)
        assertThat(text.slateTextSegments[1].decorators).isEmpty()
    }

    @Test
    fun `carousel tile belowImageTitleText bolds the entire label when the query does not match`() {
        val text = buildBelowImageTitleText(displayText = "vintage ceramics", query = "peanut")

        assertThat(text.slateTextSegments.map { it.content }).containsExactly("vintage ceramics")
        assertThat(text.slateTextSegments[0].decorators).containsExactly(TextDecorator.EMPHASIS)
    }

    @Test
    fun `carousel tiles use SquareImageTile with highlighted textLabel`() {
        val tile = buildRefinementCarouselTile(displayText = "ceramic peanut", query = "peanut")

        assertThat(tile.imageTile).isNull()
        val squareImageTile = tile.squareImageTile
        assertThat(squareImageTile).isNotNull()
        assertThat(squareImageTile!!.label).isEqualTo("ceramic peanut")
        assertThat(squareImageTile.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.SQUARE)
        with(squareImageTile.textLabel!!) {
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(slateTextSegments.map { it.content }).containsExactly("ceramic ", "peanut")
            assertThat(slateTextSegments.map { it.type }).containsOnly(TextStyleType.PARAGRAPH)
            assertThat(slateTextSegments[0].decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(slateTextSegments[1].decorators).isEmpty()
            assertThat(richText!!.segments.map { it.type }).containsOnly(TextStyleType.PARAGRAPH)
        }
    }

    @Test
    fun `carousel SquareImageTile captions use LABEL on mobile apps`() {
        setupMobileContext()
        val tile = buildRefinementCarouselTile(displayText = "ceramic peanut", query = "peanut")

        with(tile.squareImageTile!!.textLabel!!) {
            assertThat(slateTextSegments.map { it.type }).containsOnly(TextStyleType.LABEL)
            assertThat(richText!!.segments.map { it.type }).containsOnly(TextStyleType.LABEL)
        }
    }

    private fun buildBelowImageTitleText(displayText: String, query: String): SDUIText {
        return buildRefinementCarouselTile(displayText = displayText, query = query).squareImageTile!!.textLabel!!
    }

    private fun buildRefinementCarouselTile(displayText: String, query: String): Tile {
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns "https://faire.com".toHttpUrl()

        val card = SearchRefinementCardsProducer.RefinementCard(
            displayText = displayText,
            refinementQuery = displayText,
            image = Image(url = "https://cdn.faire.com/test.jpg", width = 100, height = 100),
            kind = NARROWING,
        )
        val component = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(card),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = query,
            isFramedByDividers = false,
        )

        return component.carouselComponent!!.tiles.first()
    }

    @Test
    fun `carousel tile loggingData instanceIdentifier uses displayText and image token`() {
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns "https://faire.com".toHttpUrl()

        val card1 = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Candles",
            refinementQuery = "candles",
            image = Image(url = "https://cdn.faire.com/candles.jpg", token = "img_candles"),
            kind = NARROWING,
        )
        val card2 = SearchRefinementCardsProducer.RefinementCard(
            displayText = "Home Decor",
            refinementQuery = "home decor",
            image = Image(url = "https://cdn.faire.com/home_decor.jpg", token = "img_home_decor"),
            kind = NARROWING,
        )
        val card3 = SearchRefinementCardsProducer.RefinementCard(
            displayText = "No Token",
            refinementQuery = "no token",
            image = Image(url = "https://cdn.faire.com/no_token.jpg"),
            kind = NARROWING,
        )
        val component = helper.buildGridEndRefinementCardsCarouselComponent(
            refinementCards = listOf(card1, card2, card3),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            query = "candles",
            isFramedByDividers = false,
        )

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles[0].loggingData!!.instanceIdentifier).isEqualTo("candles|img_candles")
        assertThat(tiles[0].loggingData!!.tilePosition).isEqualTo(0)
        assertThat(tiles[1].loggingData!!.instanceIdentifier).isEqualTo("home_decor|img_home_decor")
        assertThat(tiles[1].loggingData!!.tilePosition).isEqualTo(1)
        assertThat(tiles[2].loggingData!!.instanceIdentifier).isEqualTo("no_token|")
        assertThat(tiles[2].loggingData!!.tilePosition).isEqualTo(2)
    }

    @Test
    fun `search page headers send SDUIText siblings when dual write is enabled`() {
        val dualWriteHelper = buildHelper(isDualWriteEnabled = true)
        every { mockStringTranslator.get("layout.server_driven_ui.category_recommendation.text", "Candles") } returns
            "Shop Candles"
        every { mockStringTranslator.get("layout.server_driven_ui.category_recommendation.suffix_cta") } returns "See all"
        every { mockStringTranslator.get("layout.server_driven_ui.spell_check.text", "candles") } returns
            "Showing results for candles"
        mockkStatic("com.faire.layout.LayoutUrlFactoryExtensionsKt")
        every { mockUrlFactory.searchPageUrl(any(), any(), any(), any(), any()) } returns "https://faire.com".toHttpUrl()
        val httpUrl = "https://faire.com/search".toHttpUrl()

        val headers = listOf(
            dualWriteHelper.buildCategoryRecommendationLinkComponent(
                categoryName = "Candles",
                requestId = "request-id",
                httpUrl = httpUrl,
            ),
            dualWriteHelper.buildBrandsOffFaireHeaderComponent(
                escapeHatchPrefix = "Search brands off Faire for ",
                rawQuery = "candels",
                urlFactory = mockUrlFactory,
                requestId = "request-id",
                isGridImmersionEnabled = false,
            ),
            dualWriteHelper.buildSpellcheckHeaderComponent(
                spellCorrectedQuery = "candles",
                requestId = "request-id",
                textStyleType = TextStyleType.PAGE_HEADER,
                viewports = listOf(),
                isGridImmersionEnabled = false,
                query = "candels",
                escapeHatchPrefix = "Search instead for ",
                httpUrl = httpUrl,
            ),
            dualWriteHelper.buildSpellcheckSubheaderComponent(
                query = "candels",
                spellCorrectedQuery = "candles",
                requestId = "request-id",
                escapeHatchPrefix = "Search instead for ",
                httpUrl = httpUrl,
                isGridImmersionEnabled = false,
            ),
            dualWriteHelper.buildAboveFilterSectionHeaderComponent(
                requestId = "request-id",
                componentName = "test_component",
                titleText = "Test Title",
                subTitleText = "Test Subtitle",
                isGridImmersionEnabled = false,
            ),
            dualWriteHelper.buildContinuedProductGridTitleComponent(
                requestId = "request-id",
                componentName = "test_component",
                text = "More results",
                isGridImmersionEnabled = false,
            ),
        ).map { it.headerComponent!! }

        for (header in headers) {
            assertThat(header.titleElement ?: header.subTitleElement).isNotNull()
            assertThat(header.titleElement).isEqualTo(header.title?.toExpectedSibling())
            assertThat(header.subTitleElement).isEqualTo(header.subTitle?.toExpectedSibling())
        }
    }

    @Test
    fun `search page headers send no SDUIText siblings when dual write is disabled`() {
        val header = helper.buildContinuedProductGridTitleComponent(
            requestId = "request-id",
            componentName = "test_component",
            text = "More results",
            isGridImmersionEnabled = false,
        ).headerComponent!!

        assertThat(header.title!!.text).isEqualTo("More results")
        assertThat(header.titleElement).isNull()
    }

    @Test
    fun `buildAboveFilterSectionHeaderComponent uses responsive top spacing R for mobile and L for tablet+`() {
        val component = helper.buildAboveFilterSectionHeaderComponent(
            requestId = "request-id",
            componentName = "test_component",
            titleText = "Test Title",
            isGridImmersionEnabled = false,
        )

        assertThat(component.style?.responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveTopSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
        assertThat(component.style?.topSpacing).isNull()
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent in reorder treatment has muted border on desktop and xlarge with medium corner radius`() {
        stubSlateCarouselSetting(true)
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            useTreatmentStyling = true,
        )

        assertThat(component.onView).isEmpty()
        assertThat(component.carouselComponent!!.itemsPerView).isNull()
        val style = component.carouselComponent!!.style!!
        assertThat(style.cornerRadius).isEqualTo(Radius.RADIUS_M)
        assertThat(style.border!!.color).isEqualTo(ServerColor(slateColor = Color.BORDER_MUTED))
        assertThat(style.border!!.viewports).containsExactlyInAnyOrder(
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent in reorder control has no border or corner radius`() {
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
        )

        val style = component.carouselComponent!!.style!!
        assertThat(style.border).isNull()
        assertThat(style.cornerRadius).isNull()
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent has correct logging component name`() {
        every {
            mockStringTranslator.get("layout.server_driven_ui.irrelevant_products_carousel.title.v3")
        } returns "You might also like"

        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
        )

        assertThat(component.loggingData?.componentName)
            .isEqualTo(ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name)
        assertThat(component.viewports).isEmpty()
    }

    @Test
    fun `buildIrrelevantProductCarouselComponent includes carousel impression event`() {
        every {
            mockStringTranslator.get("layout.server_driven_ui.irrelevant_products_carousel.title.v3")
        } returns "You might also like"

        val responsiveRowIndex = ResponsiveInt(
            mobileAndAbove = 4,
            tabletAndAbove = 3,
            desktopAndAbove = 3,
            xLargeAndAbove = 3,
        )
        val responsiveGridWidth = ResponsiveInt(
            mobileAndAbove = 2,
            tabletAndAbove = 4,
            desktopAndAbove = 5,
            xLargeAndAbove = 6,
        )
        val responsiveAbsoluteStart = ResponsiveInt(
            mobileAndAbove = 9,
            tabletAndAbove = 13,
            desktopAndAbove = 16,
            xLargeAndAbove = 19,
        )
        val brandToken = "brand_test".toToken<BRAND>()
        val component = helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            carouselImpressionEvent = SearchCarouselImpressionEvent(
                rowStartIndex = responsiveRowIndex,
                primaryGridViewPortWidth = responsiveGridWidth,
                carouselAbsoluteStartIndex = responsiveAbsoluteStart,
            ),
            postSlottingCandidateSetId = "kq5u8hpqx3tc4fmjdgbn",
        )

        with(component.carouselComponent!!.logImpressionEvent!!) {
            assertThat(eventName).isEqualTo("search-carousel-action_category_impression")
            assertThat(parameters).containsExactly(
                "request-id",
                ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name,
            )
            assertThat(postSlottingCandidateSetId).isEqualTo("kq5u8hpqx3tc4fmjdgbn")
            assertThat(rowStartIndex).isEqualTo(responsiveRowIndex)
            assertThat(primaryGridViewPortWidth).isEqualTo(responsiveGridWidth)
            assertThat(carouselViewPortWidth).isEqualTo(
                ResponsiveInt(
                    mobileAndAbove = 1,
                    tabletAndAbove = 1,
                    desktopAndAbove = 1,
                    xLargeAndAbove = 1,
                ),
            )
            assertThat(carouselAbsoluteStartIndex).isEqualTo(responsiveAbsoluteStart)
        }
    }

    @Test
    fun `buildCarouselHorizontalLineComponent for irrelevance carousel returns DividerComponent and is desktop-only`() {
        val component = helper.buildCarouselHorizontalLineComponent(
            position = TOP,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )

        assertThat(component.dividerComponent).isNotNull()
        assertThat(component.viewports).containsExactlyInAnyOrder(
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
    }

    @Test
    fun `buildBrandSearchDividerComponent returns DividerComponent`() {
        val component = helper.buildBrandSearchDividerComponent(requestId = "request-id")

        assertThat(component.dividerComponent).isNotNull()
        assertThat(component.viewports).containsExactlyInAnyOrder(
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
    }

    @Test
    fun `buildCarouselHorizontalLineComponent for irrelevance carousel top position has correct spacing`() {
        val component = helper.buildCarouselHorizontalLineComponent(
            position = TOP,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )

        assertThat(component.style?.responsiveTopSpacing?.desktopAndAbove).isEqualTo(Spacing.XL)
        assertThat(component.style?.responsiveBottomSpacing?.desktopAndAbove).isEqualTo(Spacing.L)
    }

    @Test
    fun `buildCarouselHorizontalLineComponent for irrelevance carousel bottom position has correct spacing`() {
        val component = helper.buildCarouselHorizontalLineComponent(
            position = BOTTOM,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )

        assertThat(component.style?.responsiveTopSpacing?.desktopAndAbove).isEqualTo(Spacing.L)
        assertThat(component.style?.responsiveBottomSpacing?.desktopAndAbove).isEqualTo(Spacing.XL)
    }

    @Test
    fun `buildCarouselHorizontalLineComponent for irrelevance carousel has correct component name`() {
        val topComponent = helper.buildCarouselHorizontalLineComponent(
            position = TOP,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )
        val bottomComponent = helper.buildCarouselHorizontalLineComponent(
            position = BOTTOM,
            requestId = "request-id",
            componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
        )

        assertThat(topComponent.loggingData?.componentName)
            .isEqualTo("search_horizontal_line_top_relevance_carousel_web")
        assertThat(bottomComponent.loggingData?.componentName)
            .isEqualTo("search_horizontal_line_bottom_relevance_carousel_web")
    }

    private fun createLeanProductTile(
        productToken: String,
        brandToken: Token<BRAND>,
        settingsToAssignOnView: List<String> = listOf(),
        imageCount: Int = 0,
        findSimilarProductsMetadata: FindSimilarProductsMetadata? = null,
    ): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = productToken,
                name = "Test Product",
                brandToken = brandToken.id,
            ),
            findSimilarProductsMetadata = findSimilarProductsMetadata,
            bestImage = Image(
                url = "https://cdn.faire.com/test.jpg",
                width = 100,
                height = 100,
            ),
            settingsToAssignOnView = settingsToAssignOnView,
            images = (1..imageCount).map { Image(url = "https://cdn.faire.com/img_${productToken}_$it.jpg") },
        )
    }

    private fun createBrand(brandToken: Token<BRAND>): LeanProductTile.Brand {
        return LeanProductTile.Brand(
            token = brandToken.id,
            name = "Test Brand",
        )
    }

    // Use mobile-app context so tiles are built as SduiProductTile (productTile field),
    // which is the path used by mobile clients where the carousel is active.
    private fun setupMobileContext() {
        val mockRequestInfo = mockk<RequestInformation>()
        every { mockRequestInfo.isMobileApp } returns true
        every { mockRequestInformationProvider.getIfInScope() } returns mockRequestInfo
    }

    @Test
    fun `carousel setting on - all tiles get carousel config, first tile gets showHint when it has multiple images`() {
        setupMobileContext()
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_3", brandToken = brandToken, imageCount = 2),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = true,
        )

        assertThat(components).hasSize(3)
        val carousels = components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!.imageCarousel
        }
        for (carousel in carousels) {
            assertThat(carousel!!.mobileAndAbove!!.enabled).isTrue()
            assertThat(carousel.mobileAndAbove!!.loop).isTrue()
            assertThat(carousel.mobileAndAbove!!.dots).isTrue()
            assertThat(carousel.desktopAndAbove!!.enabled).isFalse()
        }
        assertThat(carousels[0]!!.mobileAndAbove!!.showHint).isTrue()
        assertThat(carousels[1]!!.mobileAndAbove!!.showHint).isFalse()
        assertThat(carousels[2]!!.mobileAndAbove!!.showHint).isFalse()
        assertThat(carousels.count { it!!.mobileAndAbove!!.showHint == true }).isEqualTo(1)
    }

    @Test
    fun `carousel setting on - no showHint when first tile has only one image`() {
        setupMobileContext()
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 1),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_3", brandToken = brandToken, imageCount = 2),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = true,
        )

        val carousels = components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!.imageCarousel
        }
        assertThat(carousels).allMatch { it!!.mobileAndAbove!!.showHint == false }
        assertThat(components.flatMap { it.onView }.mapNotNull { it.recordMilestone }).isEmpty()
    }

    @Test
    fun `carousel setting off - no imageCarousel on any tile`() {
        setupMobileContext()
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = false,
        )

        assertThat(components).hasSize(2)
        for (component in components) {
            assertThat(component.tileWrapperComponent!!.tile!!.productTile!!.product!!.imageCarousel).isNull()
        }
    }

    @Test
    fun `carousel assignment is on first multi-image tile with MOBILE and TABLET viewports in both on and off buckets`() {
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        // tile0: 1 image (not eligible), tile1: 2 images (first eligible)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 1),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
        )

        listOf(true, false).forEach { isCarouselEnabled ->
            setupMobileContext()
            val components = helper.buildProductTileComponents(
                renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
                leanProductTiles = tiles,
                brandsByToken = mapOf(brandToken to brand),
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(),
                requestId = "req",
                urlFactory = mockUrlFactory,
                container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                startIndex = 0,
                isFirstPage = true,
                isImageCarouselEnabled = isCarouselEnabled,
            )
            // tile1 (first multi-image tile) gets the carousel assignment with MOBILE + TABLET
            val carouselAssign = components[1].onView.single {
                it.assignSetting?.settingName == MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name
            }.assignSetting!!
            assertThat(carouselAssign.viewports).containsExactlyInAnyOrder(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
            )
            // tile0 (single-image) does NOT get the carousel assignment
            assertThat(components[0].onView.mapNotNull { it.assignSetting?.settingName })
                .doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)

            val recordMilestoneActions = components[1].onView.mapNotNull { it.recordMilestone }
            assertThat(recordMilestoneActions).isEmpty()
        }
    }

    @Test
    fun `carousel assignment records milestone on first tile when it has multiple images`() {
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
        )

        setupMobileContext()
        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = true,
        )

        assertThat(components[0].onView.mapNotNull { it.recordMilestone }).hasSize(1)
        val recordMilestone = components[0].onView.single { it.recordMilestone != null }.recordMilestone!!
        assertThat(recordMilestone.viewports).containsExactlyInAnyOrder(
            WebClientSize.MOBILE,
            WebClientSize.TABLET,
        )
        assertThat(components[1].onView.mapNotNull { it.recordMilestone }).isEmpty()
    }

    @Test
    fun `no carousel assignment when no tiles have multiple images`() {
        setupMobileContext()
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 1),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 1),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = true,
        )

        assertThat(components).hasSize(2)
        for (component in components) {
            assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
                .doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        }
    }

    @Test
    fun `carousel setting on and not first page - no tile gets showHint`() {
        setupMobileContext()
        val brandToken = "br_test".toToken<BRAND>()
        val brand = createBrand(brandToken)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = false,
            isImageCarouselEnabled = true,
        )

        assertThat(components).hasSize(2)
        for (component in components) {
            val showHint = component.tileWrapperComponent!!.tile!!.productTile!!.product!!
                .imageCarousel?.mobileAndAbove?.showHint
            assertThat(showHint).isFalse()
            assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
                .doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        }
    }

    @Test
    fun `carousel - filtered first tile makes next rendered tile the hint target when it has multiple images`() {
        setupMobileContext()
        val brandToken = "br_real".toToken<BRAND>()
        val missingBrandToken = "br_missing".toToken<BRAND>()
        val brand = createBrand(brandToken)
        // tile0: 2 images but brand is NOT in brandsByToken (will be filtered by buildTiles)
        // tile1: 2 images with valid brand (should be first visible carousel-eligible tile)
        val tiles = listOf(
            createLeanProductTile(productToken = "p_1", brandToken = missingBrandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_2", brandToken = brandToken, imageCount = 2),
            createLeanProductTile(productToken = "p_3", brandToken = brandToken, imageCount = 2),
        )

        val components = helper.buildProductTileComponents(
            renderableTileAdaptor = helper.getRenderableTileAdaptorOrNull(),
            leanProductTiles = tiles,
            brandsByToken = mapOf(brandToken to brand), // missingBrandToken intentionally absent
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = mockUrlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = true,
        )

        // tile0 is filtered out — tile1 becomes the first rendered tile and gets showHint
        assertThat(components).hasSize(2)
        val carousels = components.map {
            it.tileWrapperComponent!!.tile!!.productTile!!.product!!.imageCarousel
        }
        assertThat(carousels[0]!!.mobileAndAbove!!.showHint).isTrue()
        assertThat(carousels[1]!!.mobileAndAbove!!.showHint).isFalse()
        val assignSetting = components[0].onView.single {
            it.assignSetting?.settingName == MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name
        }.assignSetting!!
        assertThat(assignSetting.viewports).containsExactlyInAnyOrder(
            WebClientSize.MOBILE,
            WebClientSize.TABLET,
        )
    }

    private fun enableHeaderCommunityComponent() {
        val retailerSession = mockk<RetailerSessionData>(relaxed = true)
        every { mockSessionDataProvider.get() } returns retailerSession
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSession) } returns true
    }

    private fun TextElement.toExpectedSibling(): SDUIText {
        return SDUITextFactory.convertTextElementToSDUIText(this, TEXT_ACCESSIBILITY_ATTRIBUTE_H1)
    }

    private fun buildHelper(isDualWriteEnabled: Boolean): SearchPageSDUIComponentHelpers {
        return SearchPageSDUIComponentHelpers(
            sduiNavigationLinkResolver = mockNavigationLinkResolver,
            stringTranslator = mockStringTranslator,
            requestInformationProvider = mockRequestInformationProvider,
            settings = mockSettings,
            sessionDataProvider = mockSessionDataProvider,
            headerCommunityComponentResolver = headerCommunityComponentResolver,
            findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            renderableTileAdaptorResolver = mockRenderableTileAdaptorResolver,
            productTileComponentsBuilder = ProductTileComponentsBuilder(
                sduiNavigationLinkResolver = mockNavigationLinkResolver,
                requestInformationProvider = mockRequestInformationProvider,
                env = mockEnv,
                sessionDataProvider = mockSessionDataProvider,
                retailerMilestoneDataLoader = mockRetailerMilestoneDataLoader,
                findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            ),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
        )
    }
}
