package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryPathIdentifiers.FOOTWEAR_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.MEN_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.category.CategoryTree
import com.faire.category.CategoryValidator
import com.faire.category.GeneralizedCategoryResponse
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_APPAREL_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.LayoutSetting.DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX
import com.faire.layout.ResponsiveValue
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseFullWidthTitleBannerImageRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseFlashSalesRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecentlyViewedSduiRecommenderV2
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecommendedBrandsSduiProducerRecommender
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseWarehouseSaleRecommender
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageMarketAnnouncementBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductLayoutSduiRecommenderV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageShowroomMobileProductLayoutSduiRecommenderV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageVisualNavigationRecommender
import com.faire.layout.category_page.global_layout_recommenders.InsiderShoppingPageUpsellBannerRecommender
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesSduiRecommenderV2
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.server_driven_ui_page_composers.ScrollAwayFilterBarModeResolver
import com.faire.layout_compiler.GlobalComponentRecommender
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSection
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val DEFAULT_STACK_ROW_SPACING = ResponsiveValue.responsive(
    mobileAndAbove = Spacing.R,
    tabletAndAbove = Spacing.L,
    desktopAndAbove = Spacing.L,
    xLargeAndAbove = Spacing.L,
)

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageLayoutCompilerTemplateTest {
    private lateinit var browseConfigFetcher: BrowseConfigFetcher
    private lateinit var sessionDataProvider: SessionDataProvider
    private lateinit var categoryValidator: CategoryValidator
    private lateinit var settings: Settings
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>
    private lateinit var categoryPageGridHelper: CategoryPageGridHelper
    private lateinit var navigationTreeService: NavigationTreeService
    private lateinit var pageTemplateSelector: PageTemplateSelector
    private lateinit var compiler: CategoryPageLayoutCompiler

    private val retailerToken = "ret_test".toToken<RETAILER>()
    private val sessionData = mockk<SessionData>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>(relaxed = true)
    private val requestInformation = mockk<RequestInformation>()
    private val scrollAwayFilterBarModeResolver = mockk<ScrollAwayFilterBarModeResolver> {
        every { resolveForCategoryPage(any(), any()) } returns null
    }

    @BeforeEach
    fun setUp() {
        browseConfigFetcher = mockk(relaxed = true)
        sessionDataProvider = mockk(relaxed = true)
        categoryValidator = mockk(relaxed = true)
        settings = mockk(relaxed = true)
        actionScopedRequestInformation = mockk(relaxed = true)
        navigationTreeService = mockk(relaxed = true)
        categoryPageGridHelper = mockk {
            every { getRetailerToken() } returns retailerToken
            every { getTopSectionContentWidth(any()) } answers { callOriginal() }
            every { getFpsSectionContentWidth(any(), any()) } answers { callOriginal() }
            every { getFpsSectionTopPadding(any(), any()) } answers { callOriginal() }
            every { getFilterBarLoggingData(any()) } answers { callOriginal() }
        }
        pageTemplateSelector = mockk(relaxed = true)

        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.isWeb } returns true
        every { requestInformation.isIosApp } returns false
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { navigationTree.findGeneralCategoryByPathIdentifier(any()) } returns null
        every { browseConfigFetcher.getBrowsePageTemplate(any(), any()) } returns null
        every { categoryValidator.parseGeneralizedCategory(any(), any(), any()) } returns
            GeneralizedCategoryResponse.Invalid("not a generalized category")

        every { navigationTreeService.getTree() } returns navigationTree
        every { navigationTree.findNavigationPath(any()) } returns "home_living"
        every { settings.get(any<RetailerSessionData>(), CATNAV_REDESIGN_XP_261120) } returns false

        compiler = createCompiler()
    }

    private fun createCompiler(): CategoryPageLayoutCompiler {
        return CategoryPageLayoutCompiler(
            browseConfigFetcher = browseConfigFetcher,
            sessionDataProvider = sessionDataProvider,
            categoryValidator = categoryValidator,
            settings = settings,
            actionScopedRequestInformation = actionScopedRequestInformation,
            categoryPageGridHelper = categoryPageGridHelper,
            navigationTreeService = navigationTreeService,
            pageTemplateSelector = pageTemplateSelector,
            layoutCompilerContextProvider = mockk(relaxed = true),
            scrollAwayFilterBarModeResolver = scrollAwayFilterBarModeResolver,
        )
    }

    @Test
    fun `browse template path resolves template from algotorial config`() {
        val browseTemplate = listOf("RecommenderA", "RecommenderB")
        val context = newContext(pathIdentifier = "home_living")
        every { browseConfigFetcher.getBrowsePageTemplate(retailerToken, "home_living") } answers { browseTemplate }

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).isEqualTo(browseTemplate)
    }

    @Test
    fun `dynamic ordering path resolves template from setting when key exists for C1 generalized`() {
        val pathIdentifier = "home_living"
        val dynamicTemplate = listOf("RecommenderX", "RecommenderY")
        val context = newContext(pathIdentifier = pathIdentifier)
        stubGeneralCategory(pathIdentifier)
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf(
            C1_DEFAULT to dynamicTemplate,
        )

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).isEqualTo(dynamicTemplate)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            APPAREL_PATH_IDENTIFIER,
            ACCESSORIES_PATH_IDENTIFIER,
            FOOTWEAR_PATH_IDENTIFIER,
            WOMEN_PATH_IDENTIFIER,
            MEN_PATH_IDENTIFIER,
        ],
    )
    fun `dynamic ordering path resolves C1 apparel paths from C1_DEFAULT`(pathIdentifier: String) {
        val dynamicTemplate = listOf("RecommenderX", "RecommenderY")
        val context = newContext(pathIdentifier = pathIdentifier)
        stubGeneralCategory(pathIdentifier)
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf(
            C1_DEFAULT to dynamicTemplate,
        )

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).isEqualTo(dynamicTemplate)
    }

    @Test
    fun `dynamic ordering path resolves template from setting for C2 apparel specific key`() {
        val pathIdentifier = "apparel|womens_apparel_2"
        val dynamicTemplate = listOf("RecommenderP", "RecommenderQ")
        val context = newContext(pathIdentifier = pathIdentifier)
        stubGeneralCategory(pathIdentifier)
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf(
            C2_APPAREL_SPECIFIC to dynamicTemplate,
        )

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).isEqualTo(dynamicTemplate)
    }

    @Test
    fun `falls back to FALLBACK_TEMPLATE for C4+ paths, which already includes visual navigation`() {
        val pathIdentifier = "home_living|bath|towels|new_arrivals"
        val context = newContext(pathIdentifier = pathIdentifier)
        stubGeneralCategory(pathIdentifier)
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf(
            C3_DEFAULT to listOf("RecommenderZ"),
        )

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).contains(CategoryPageVisualNavigationRecommender::class.java.simpleName)
    }

    @Test
    fun `falls back to FALLBACK_TEMPLATE when mobile`() {
        val context = newContext(pathIdentifier = "home_living")
        every { requestInformation.isMobileApp } returns true
        stubGeneralCategory("home_living")

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).contains(
            CategoryPageVisualNavigationRecommender::class.java.simpleName,
            BrowseRecommendedBrandsSduiProducerRecommender::class.java.simpleName,
        )
    }

    @Test
    fun `falls back to FALLBACK_TEMPLATE when dynamic map has no entry for computed key`() {
        val pathIdentifier = "home_living"
        val context = newContext(pathIdentifier = pathIdentifier)
        stubGeneralCategory(pathIdentifier)
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf()

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).contains(
            CategoryPageVisualNavigationRecommender::class.java.simpleName,
            BrowseRecommendedBrandsSduiProducerRecommender::class.java.simpleName,
        )
    }

    @Test
    fun `returns null when secondaryIdentifier is null`() {
        val context = newContext(pathIdentifier = null)

        val result = compiler.getOrderedRecommenderClassNames(context)

        assertThat(result).isNull()
    }

    @Test
    fun `FALLBACK_TEMPLATE contains all expected recommenders`() {
        val context = newContext(pathIdentifier = "home_living")
        stubGeneralCategory("home_living")
        every { settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION) } returns mapOf()

        val template = checkNotNull(compiler.getOrderedRecommenderClassNames(context))
        assertThat(template).contains(
            CategoryPageVisualNavigationRecommender::class.java.simpleName,
            CategoryPageMarketAnnouncementBannerSduiProducerRecommender::class.java.simpleName,
            InsiderShoppingPageUpsellBannerRecommender::class.java.simpleName,
            CategoryPageBuyFromSamplesSduiRecommenderV2::class.java.simpleName,
            BrowseRecommendedBrandsSduiProducerRecommender::class.java.simpleName,
            BrowseRecentlyViewedSduiRecommenderV2::class.java.simpleName,
            BrowseFlashSalesRecommender::class.java.simpleName,
            BrowseWarehouseSaleRecommender::class.java.simpleName,
            BrowseFullWidthTitleBannerImageRecommender::class.java.simpleName,
            CategoryPageCommunityCategoryBannerLayoutGlobalRecommender::class.java.simpleName,
            CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender::class.java.simpleName,
            CategoryPageNewApparelProductLayoutSduiRecommenderV2::class.java.simpleName,
            CategoryPageShowroomMobileProductLayoutSduiRecommenderV2::class.java.simpleName,
        )
        assertThat(template.filter { it == BrowseRecommendedBrandsSduiProducerRecommender::class.java.simpleName }).hasSize(1)
        assertThat(template).doesNotContain("BrowseRecommendedBrandsRecommender")
        assertThat(template.last())
            .isEqualTo(CategoryPageMarketAnnouncementBannerSduiProducerRecommender::class.java.simpleName)
    }

    @Test
    fun `getPageTemplate builds only the carousels stack section for TOP placement`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))

        val pageTemplate = compiler.getPageTemplate(context)

        val sections = pageTemplate.sectionsBuilder(SourceComponentMap.empty())
        assertThat(sections).hasSize(1)
        assertThat(sections.single()).isInstanceOf(TemplateSection.Stack::class.java)
    }

    @Test
    fun `getPageTemplate zeroes the stack row spacing on a seasonal hub on web`() {
        val context = newContext(pathIdentifier = FALL_SHOP)
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))

        assertThat(stackSectionOf(context).rowSpacing)
            .isEqualTo(ResponsiveValue.uniform(Spacing.SPACING_NONE))
    }

    @Test
    fun `getPageTemplate keeps the default stack row spacing off a seasonal hub`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))

        assertThat(stackSectionOf(context).rowSpacing).isEqualTo(DEFAULT_STACK_ROW_SPACING)
    }

    @Test
    fun `getPageTemplate keeps the default stack row spacing on a seasonal hub in the apps`() {
        val context = newContext(pathIdentifier = FALL_SHOP)
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        every { requestInformation.isWeb } returns false
        every { requestInformation.isMobileApp } returns true

        assertThat(stackSectionOf(context).rowSpacing).isEqualTo(DEFAULT_STACK_ROW_SPACING)
    }

    @Test
    fun `getPageTemplate drops the stack row spacing for treatment retailers off a seasonal hub`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        givenCatNavRedesignTreatment(isInTreatment = true)

        assertThat(stackSectionOf(context).rowSpacing)
            .isEqualTo(ResponsiveValue.uniform(Spacing.SPACING_NONE))
    }

    @Test
    fun `getPageTemplate keeps the default stack row spacing for control retailers`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        givenCatNavRedesignTreatment(isInTreatment = false)

        assertThat(stackSectionOf(context).rowSpacing).isEqualTo(DEFAULT_STACK_ROW_SPACING)
    }

    @Test
    fun `getPageTemplate drops the stack row spacing for treatment retailers on a brand-first page`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        givenCatNavRedesignTreatment(isInTreatment = true, isProductBased = false)

        assertThat(stackSectionOf(context).rowSpacing)
            .isEqualTo(ResponsiveValue.uniform(Spacing.SPACING_NONE))
    }

    private fun givenCatNavRedesignTreatment(isInTreatment: Boolean, isProductBased: Boolean = true) {
        val retailerSessionData = mockk<RetailerSessionData>()
        every { sessionDataProvider.get() } returns retailerSessionData
        every { navigationTree.findCategoryByPathIdentifier(any(), any()) } returns
            Category(isProductBased = isProductBased)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns isInTreatment
    }

    private fun stackSectionOf(context: TestLayoutCompilerContext): TemplateSection.Stack {
        val sections = compiler.getPageTemplate(context).sectionsBuilder(SourceComponentMap.empty())
        return sections.filterIsInstance<TemplateSection.Stack>().single()
    }

    @Test
    fun `getPageTemplate builds only the FPS placeholder section for FPS placement`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(
            CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.FPS, pathIdentifier = "home_living"),
        )
        stubFpsSectionResolution()

        val pageTemplate = compiler.getPageTemplate(context)

        val sections = pageTemplate.sectionsBuilder(SourceComponentMap.empty())
        assertThat(sections).hasSize(1)
        assertThat(sections.single()).isInstanceOf(TemplateSection.FilterablePaginated::class.java)
    }

    @Test
    fun `getPageTemplate builds both sections for unset viewLayoutPlacement`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(pathIdentifier = "home_living"))
        stubFpsSectionResolution()

        val pageTemplate = compiler.getPageTemplate(context)

        val sections = pageTemplate.sectionsBuilder(SourceComponentMap.empty())
        assertThat(sections).hasSize(2)
        assertThat(sections).anyMatch { it is TemplateSection.Stack }
        assertThat(sections).anyMatch { it is TemplateSection.FilterablePaginated }
    }

    private fun stubFpsSectionResolution() {
        every {
            settings.get(retailerToken, DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX)
        } returns setOf()
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { sessionDataProvider.get() } returns null
        every {
            pageTemplateSelector.getTemplate(
                pageNumber = 1,
                categoryPathIdentifier = any(),
                navigationTree = any(),
                requestInformation = any(),
            )
        } returns PageTemplateSelector.PageTemplateData(template = mockk(relaxed = true), offset = 0)
    }

    @Test
    fun `getPageTemplate builds a page template from the same resolved recommenders as getOrderedRecommenderClassNames`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        stubGeneralCategory("home_living")
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isWeb } returns false
        val visualNavigationRecommender =
            mockk<GlobalComponentRecommender<RecommenderData, RecommenderData>>(relaxed = true)
        every { visualNavigationRecommender.getRecommenderClassName() } returns
            CategoryPageVisualNavigationRecommender::class.java.simpleName
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.globalRecommenders } returns listOf(visualNavigationRecommender)
        context.setLayoutCompiler(layoutCompiler)

        val pageTemplate = compiler.getPageTemplate(context)

        assertThat(pageTemplate.orderedRecommenderClassNames(context.recommenderByClassName)).contains(
            CategoryPageVisualNavigationRecommender::class.java.simpleName,
        )
    }

    @Test
    fun `getPageTemplate always includes the trending and local hub assignment recommender`() {
        val context = newContext(pathIdentifier = "home_living")
        context.setRequest(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))
        stubGeneralCategory("home_living")
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isWeb } returns false
        val assignmentRecommender = TrendingLocalHubAssignmentSduiProducerRecommender()
        val layoutCompiler = mockk<LayoutCompiler<*>>(relaxed = true)
        every { layoutCompiler.producerBasedRecommenders } returns listOf(assignmentRecommender)
        context.setLayoutCompiler(layoutCompiler)

        val pageTemplate = compiler.getPageTemplate(context)

        assertThat(pageTemplate.orderedRecommenderClassNames(context.recommenderByClassName)).contains(
            TrendingLocalHubAssignmentSduiProducerRecommender::class.java.simpleName,
        )
    }

    private fun newContext(pathIdentifier: String?): TestLayoutCompilerContext {
        val context = TestLayoutCompilerContext(
            retailerTokenOptional = retailerToken,
            categoryTree = navigationTree,
        )
        context.setSecondaryIdentifier(pathIdentifier)
        return context
    }

    private fun stubGeneralCategory(pathIdentifier: String) {
        every { navigationTree.findGeneralCategoryByPathIdentifier(pathIdentifier) } returns
            Category(pathIdentifier = pathIdentifier)
    }

    private inner class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>,
        override val categoryTree: CategoryTree,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData get() = this@CategoryPageLayoutCompilerTemplateTest.sessionData
        override val navigationTree: CategoryTree get() = this@CategoryPageLayoutCompilerTemplateTest.navigationTree
    }
}
