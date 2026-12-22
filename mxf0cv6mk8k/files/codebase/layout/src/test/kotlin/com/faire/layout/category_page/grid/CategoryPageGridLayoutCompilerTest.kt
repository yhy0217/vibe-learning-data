package com.faire.layout.category_page.grid

import com.faire.category.CategoryPathIdentifiers.FAIRE_SOURCE
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryPathIdentifiers.REORDER_HUB
import com.faire.category.CategoryTree
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.fillComponentIdentifiers
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.layout.page_template.LayoutPageTemplateModule
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSectionRenderer
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FlowLayout
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.ViewLayout
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.reflect.KClass

private const val TAXONOMY_CATEGORY = "home_living"
private const val HUB_CATEGORY = "women"
private const val BRAND_CATEGORY = "brands"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridLayoutCompilerTest {
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val navigationTree = mockk<CategoryTree>()

    private val legacySelector = Guice.createInjector(
        LayoutPageTemplateModule,
        object : KAbstractModule() {
            override fun configure() {
                bind<Settings>().toInstance(settings)
                bind<SessionDataProvider>().toInstance(sessionDataProvider)
                bindTypeLiteral<ActionScopedOptional<RequestInformation>>().toInstance(requestInformationProvider)
            }
        },
    ).getInstance(PageTemplateSelector::class.java)

    private val productGridCompiler = CatNavProductGridLayoutCompiler(
        settings = settings,
        impressionPathResolver = GridFixtures.impressionPathResolver(),
    )
    private val brandGridCompiler = CatNavBrandGridLayoutCompiler(
        settings = settings,
        impressionPathResolver = GridFixtures.impressionPathResolver(),
    )

    @BeforeEach
    fun setUp() {
        every { navigationTree.findCategoryByPathIdentifier(any(), any()) } returns null
        stubSetting(APP_SMALL_BRAND_TILES_MIGRATION_261022, false)
        stubSetting(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
    }

    @ParameterizedTest
    @CsvSource(
        "$TAXONOMY_CATEGORY, PRODUCT, false, 1, 60",
        "$TAXONOMY_CATEGORY, PRODUCT, false, 3, 60",
        "$HUB_CATEGORY, HUB, false, 1, 60",
        "$FALL_SHOP, HUB, false, 1, 60",
        "$FAIRE_SOURCE, HUB, false, 1, 36",
        "$REORDER_HUB, PRODUCT, false, 1, 60",
        "$REORDER_HUB, PRODUCT, true, 1, 60",
        "$TAXONOMY_CATEGORY, PRODUCT, true, 1, 10",
        "$TAXONOMY_CATEGORY, PRODUCT, true, 2, 10",
        "$HUB_CATEGORY, HUB, true, 1, 10",
    )
    fun `grid and page size match the legacy template`(
        categoryPathIdentifier: String,
        categoryKind: CategoryKind,
        isMobileApp: Boolean,
        pageNumber: Long,
        expectedPageSize: Long,
    ) {
        when (categoryKind) {
            CategoryKind.PRODUCT -> stubCategory(categoryPathIdentifier, isProductBased = true)
            CategoryKind.HUB -> stubHubCategory(categoryPathIdentifier)
        }

        assertGridMatchesLegacy(categoryPathIdentifier, isMobileApp, expectedPageSize, pageNumber)
    }

    @Test
    fun `product category impressions use the legacy product catnav search path`() {
        stubCategory(GridFixtures.PRODUCT_CATEGORY, isProductBased = true)

        assertThat(productGridCompiler.getImpressionBasePath(context(GridFixtures.PRODUCT_CATEGORY, isMobileApp = false)))
            .isEqualTo(GridFixtures.PRODUCT_IMPRESSION_PATH)
    }

    @Test
    fun `brand category impressions use the legacy brand catnav search path`() {
        stubCategory(GridFixtures.BRAND_CATEGORY, isProductBased = false)

        assertThat(brandGridCompiler.getImpressionBasePath(context(GridFixtures.BRAND_CATEGORY, isMobileApp = false)))
            .isEqualTo(GridFixtures.BRAND_IMPRESSION_PATH)
    }

    @Test
    fun `web taxonomy category renders a partial page like legacy`() {
        stubCategory(TAXONOMY_CATEGORY, isProductBased = true)

        assertGridMatchesLegacy(TAXONOMY_CATEGORY, isMobileApp = false, expectedPageSize = 60L, tileCount = 7)
    }

    @Test
    fun `app brand category renders the legacy app grid when small brand tiles are on`() {
        stubCategory(BRAND_CATEGORY, isProductBased = false)
        stubSetting(APP_SMALL_BRAND_TILES_MIGRATION_261022, true)

        val section = assertGridMatchesLegacy(BRAND_CATEGORY, isMobileApp = true, expectedPageSize = 10L)

        assertThat(section.flowLayout().responsiveComponentLayoutConfigs!!.mobileAndAbove.map { it.componentWidth })
            .containsOnly(50f)
    }

    @Test
    fun `app brand category renders the legacy brand-first grid when small brand tiles are off`() {
        stubCategory(BRAND_CATEGORY, isProductBased = false)

        val section = assertGridMatchesLegacy(BRAND_CATEGORY, isMobileApp = true, expectedPageSize = 10L)

        assertThat(section.flowLayout().responsiveComponentLayoutConfigs!!.mobileAndAbove.map { it.componentWidth })
            .containsOnly(100f)
    }

    @Test
    fun `app brand category renders the legacy brand-first grid without a retailer session`() {
        stubCategory(BRAND_CATEGORY, isProductBased = false)
        stubSetting(APP_SMALL_BRAND_TILES_MIGRATION_261022, true)

        assertGridMatchesLegacy(
            BRAND_CATEGORY,
            isMobileApp = true,
            expectedPageSize = 10L,
            sessionData = FakeLoggedOutSessionData,
        )

        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), APP_SMALL_BRAND_TILES_MIGRATION_261022) }
    }

    @Test
    fun `web brand category renders the legacy grid without reading the small brand tiles setting`() {
        stubCategory(BRAND_CATEGORY, isProductBased = false)

        assertGridMatchesLegacy(BRAND_CATEGORY, isMobileApp = false, expectedPageSize = 60L)

        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), APP_SMALL_BRAND_TILES_MIGRATION_261022) }
    }

    @ParameterizedTest
    @CsvSource(
        "false, 1",
        "false, 3",
        "true, 1",
    )
    fun `empty grid matches the legacy empty template`(isMobileApp: Boolean, pageNumber: Long) {
        stubCategory(TAXONOMY_CATEGORY, isProductBased = true)
        val header = Component(
            headerComponent = HeaderComponent(),
            loggingData = ComponentLoggingData(componentName = "empty_header"),
        )
        val context = context(TAXONOMY_CATEGORY, isMobileApp, pageNumber)
        every { requestInformationProvider.getOrThrow() } returns context.requestInformation

        val section = render(context, CategoryPageEmptyGridProducerRecommender::class to listOf(header))

        val legacyLayoutConfig = legacySelector.getEmptyTemplate(pageNumber.toInt())
            .getFPSLayoutConfig(aboveFilterBarLayoutComponents = null, components = listOf(header))
            .layoutConfig
        with(section) {
            assertThat(components.withoutIds()).isEqualTo(listOf(header).fillComponentIdentifiers().withoutIds())
            assertThat(flowLayout().responsiveComponentLayoutConfigs).isEqualTo(legacyLayoutConfig)
        }
    }

    @ParameterizedTest
    @CsvSource("2", "5")
    fun `app later-page empty grid places nothing like legacy`(pageNumber: Long) {
        stubCategory(TAXONOMY_CATEGORY, isProductBased = true)
        val context = context(TAXONOMY_CATEGORY, isMobileApp = true, pageNumber = pageNumber)

        val viewLayout = renderViewLayout(
            context,
            CategoryPageEmptyGridProducerRecommender::class to listOf(Component(headerComponent = HeaderComponent())),
        )

        assertThat(viewLayout.content).isEmpty()
    }

    @Test
    fun `product grid has no row or column spacing by default`() {
        stubCategory(TAXONOMY_CATEGORY, isProductBased = true)

        val flowLayout = renderGrid(TAXONOMY_CATEGORY, isMobileApp = false, tileCount = 4).flowLayout()

        with(flowLayout) {
            assertThat(rowSpacing).isNull()
            assertThat(columnSpacing).isNull()
        }
    }

    @Test
    fun `brand grid has XS row spacing like legacy`() {
        stubCategory(BRAND_CATEGORY, isProductBased = false)

        val flowLayout = renderGrid(BRAND_CATEGORY, isMobileApp = false, tileCount = 4).flowLayout()

        with(flowLayout) {
            assertThat(rowSpacing.resolvedPerViewport()).containsOnly(Spacing.XS)
            assertThat(columnSpacing).isNull()
        }
    }

    @Test
    fun `grid immersion sets XXS column spacing like legacy`() {
        stubCategory(TAXONOMY_CATEGORY, isProductBased = true)
        stubSetting(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)

        val flowLayout = renderGrid(TAXONOMY_CATEGORY, isMobileApp = true, tileCount = 4).flowLayout()

        with(flowLayout) {
            assertThat(rowSpacing).isNull()
            assertThat(columnSpacing.resolvedPerViewport()).containsOnly(Spacing.XXS)
        }
    }

    @Test
    fun `view instance comes from the compiled request navigation path`() {
        val productContext = context(navigationPath = FAIRE_SOURCE, isMobileApp = false, isBrandGrid = false)
        val brandContext = context(navigationPath = BRAND_CATEGORY, isMobileApp = false, isBrandGrid = true)

        assertThat(productGridCompiler.getViewInstanceIdentifier(productContext)).isEqualTo(FAIRE_SOURCE)
        assertThat(brandGridCompiler.getViewInstanceIdentifier(brandContext)).isEqualTo(BRAND_CATEGORY)
    }

    @Test
    fun `page size producer reads the page size set when the compile context was created`() {
        val context = context(navigationPath = TAXONOMY_CATEGORY, isMobileApp = false).setPageSize(60)

        assertThat(CategoryPageGridPageSizeProducer().produces(context)).isEqualTo(60L)
    }

    private fun assertGridMatchesLegacy(
        categoryPathIdentifier: String,
        isMobileApp: Boolean,
        expectedPageSize: Long,
        pageNumber: Long = 1L,
        sessionData: SessionData = GridFixtures.RETAILER_SESSION_DATA,
        tileCount: Int? = null,
    ): LayoutSection {
        val context = context(categoryPathIdentifier, isMobileApp, pageNumber, sessionData)
        every { sessionDataProvider.get() } returns sessionData
        val legacyTemplate = legacySelector.getTemplate(
            pageNumber = pageNumber.toInt(),
            categoryPathIdentifier = categoryPathIdentifier,
            navigationTree = navigationTree,
            requestInformation = context.requestInformation,
        ).template
        val tiles = tiles(tileCount ?: legacyTemplate.pageSize)

        val section = render(context, tileRecommender(categoryPathIdentifier) to tiles)

        val legacyLayoutConfig = legacyTemplate
            .getFPSLayoutConfig(aboveFilterBarLayoutComponents = null, components = tiles)
            .layoutConfig
        with(section) {
            assertThat(components.withoutIds()).isEqualTo(tiles.fillComponentIdentifiers().withoutIds())
            assertThat(flowLayout().responsiveComponentLayoutConfigs).isEqualTo(legacyLayoutConfig)
        }
        assertThat(legacyTemplate.pageSize.toLong()).isEqualTo(expectedPageSize)
        assertThat(
            compilerFor(categoryPathIdentifier).getPageSize(
                categoryPathIdentifier = categoryPathIdentifier,
                isMobileApp = isMobileApp,
                sessionData = sessionData,
            ).toLong(),
        ).isEqualTo(expectedPageSize)
        return section
    }

    private fun renderGrid(categoryPathIdentifier: String, isMobileApp: Boolean, tileCount: Int): LayoutSection {
        return render(
            context(categoryPathIdentifier, isMobileApp),
            tileRecommender(categoryPathIdentifier) to tiles(tileCount),
        )
    }

    private fun tileRecommender(categoryPathIdentifier: String): KClass<out ComponentRecommender<*, *>> {
        return if (isBrandCategory(categoryPathIdentifier)) {
            CategoryPageBrandGridProducerRecommender::class
        } else {
            CategoryPageProductGridProducerRecommender::class
        }
    }

    private fun compilerFor(categoryPathIdentifier: String?): CategoryPageGridLayoutCompiler<*> {
        return if (isBrandCategory(categoryPathIdentifier)) brandGridCompiler else productGridCompiler
    }

    private fun isBrandCategory(categoryPathIdentifier: String?): Boolean =
        CatNavPageResolver.isBrandCategory(categoryPathIdentifier, navigationTree)

    private fun render(
        context: CategoryPageGridTestContext,
        output: Pair<KClass<out ComponentRecommender<*, *>>, List<Component>>,
    ): LayoutSection = renderViewLayout(context, output).content.single().layoutSection!!

    private fun renderViewLayout(
        context: CategoryPageGridTestContext,
        output: Pair<KClass<out ComponentRecommender<*, *>>, List<Component>>,
    ): ViewLayout {
        val compiler = compilerFor(context.navigationPath)
        val template = compiler.getPageTemplate(context)
        val components = SourceComponentMap.create(
            producerOutput = mapOf(output),
            sources = template.config.sources,
        )
        return TemplateSectionRenderer.render(
            sections = template.sectionsBuilder(components),
            components = components,
            displayPageType = DisplayPageType.CATEGORY_PAGE,
            viewInstanceIdentifier = compiler.getViewInstanceIdentifier(context),
            requestId = "request-id",
        )
    }

    private fun context(
        navigationPath: String,
        isMobileApp: Boolean,
        pageNumber: Long = 1L,
        sessionData: SessionData = GridFixtures.RETAILER_SESSION_DATA,
        isBrandGrid: Boolean = isBrandCategory(navigationPath),
    ): CategoryPageGridTestContext = CategoryPageGridTestContext(
        isMobileApp = isMobileApp,
        navigationPath = navigationPath,
        navigationTree = navigationTree,
        sessionData = sessionData,
        pageNumber = pageNumber,
        isBrandGrid = isBrandGrid,
    )

    private fun tiles(count: Int): List<Component> = (1..count).map { index ->
        Component(
            tileWrapperComponent = TileWrapperComponent(),
            loggingData = ComponentLoggingData(componentName = "tile_$index"),
        )
    }

    private fun stubSetting(
        setting: TypedFeatureSetting<Boolean, RetailerSessionData>,
        value: Boolean,
    ) {
        every { settings.get(any<RetailerSessionData>(), setting) } returns value
    }

    private fun stubHubCategory(pathIdentifier: String) {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier, any()) } returns Category(
            isProductBased = true,
            treeNodeMetadata = CategoryTreeNodeMetadata(categoryGroup = CategoryTreeNodeMetadata.CategoryGroup.HUB),
        )
    }

    private fun stubCategory(pathIdentifier: String, isProductBased: Boolean) {
        every {
            navigationTree.findCategoryByPathIdentifier(pathIdentifier, any())
        } returns Category(isProductBased = isProductBased)
    }
}

internal enum class CategoryKind { PRODUCT, HUB }

private fun LayoutSection.flowLayout(): FlowLayout = layout!!.flowLayout!!

private fun List<Component>.withoutIds(): List<Component> = map { it.copy(id = null) }

private fun ResponsiveSpacing?.resolvedPerViewport(): List<Spacing?> {
    val mobile = this?.mobileAndAbove
    val tablet = this?.tabletAndAbove ?: mobile
    val desktop = this?.desktopAndAbove ?: tablet
    return listOf(mobile, tablet, desktop)
}
