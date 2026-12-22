package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.SessionData
import com.faire.layout.FixedLocaleKeyProvider
import com.faire.layout.LayoutSetting
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.seo.GetCategoryPageAiContentResponse
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.RecordingProductTypeFilterKeyResolver
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.settings.FakeSettings
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "home_living|bedding|blankets_duvets"
private const val NAVIGATION_PATH = "Home & Living|Bedding|Blankets & Duvets"
private const val DEFAULT_DESCRIPTION = "Discover and buy products for your store."
private const val AI_SUBTITLE = "AI-powered wholesale blankets & duvets"
private const val H1_TEXT = "Wholesale blankets & duvets"
private const val PRODUCT_TYPE_FILTER_KEY = "taxonomy_type:BLANKET"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryPageHeaderBannerTest {
    private val categoryMetaTagsFetcher = mockk<CategoryMetaTagsFetcher>(relaxed = true)
    private val productTypeFilterKeyResolver = RecordingProductTypeFilterKeyResolver()
    private val settings = FakeSettings.create(definitions = setOf(LayoutSetting))
    private val loggedOutCategoryBannerHelper = LoggedOutCategoryBannerHelper(settings)
    private val stringTranslator = mockk<StringTranslator>()
    private val loggedOutCategoryPageAiContentCache = mockk<LoggedOutCategoryPageAiContentCache>(relaxed = true)
    private val localeKeyProvider = FixedLocaleKeyProvider()
    private val c4CategoryTreeNodesVisibilityResolver = mockk<C4CategoryTreeNodesVisibilityResolver>()
    private val categoryTree = buildCategoryTree()
    private val sessionData: SessionData = FakeLoggedOutSessionData

    private val recommender = LoggedOutCategoryPageHeaderBanner(
        categoryMetaTagsFetcher = categoryMetaTagsFetcher,
        productTypeFilterKeyResolver = productTypeFilterKeyResolver,
        loggedOutCategoryBannerHelper = loggedOutCategoryBannerHelper,
        stringTranslator = stringTranslator,
        loggedOutCategoryPageAiContentCache = loggedOutCategoryPageAiContentCache,
        localeKeyProvider = localeKeyProvider,
        c4CategoryTreeNodesVisibilityResolver = c4CategoryTreeNodesVisibilityResolver,
    )

    private val layoutElement = LayoutElement(
        type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
        placement = LayoutElement.Placement.BELOW_BREADCRUMB,
    )

    @BeforeEach
    fun setUp() {
        settings.reset()
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false
        every {
            stringTranslator.get("layout.category_page.logged_out.hero_banner.main_description")
        } returns DEFAULT_DESCRIPTION
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(PATH_IDENTIFIER, LocaleKey.ENGLISH)
        } returns null
        every { categoryMetaTagsFetcher.getH1(any()) } returns H1_TEXT
        productTypeFilterKeyResolver.clearInvocationsAndFilterKey()
    }

    @Test
    fun `updateOrRemoveElement returns null for general C2 category`() {
        val c2PathIdentifier = "home_living|bedding"
        val context = compilerContext(c2PathIdentifier)

        assertThat(recommender.updateOrRemoveElement(context, layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for general C3 category`() {
        val context = compilerContext(PATH_IDENTIFIER)

        assertThat(recommender.updateOrRemoveElement(context, layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns banner for general C3 when hero setting is off`() {
        settings.writeSingleValue(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, false)
        val context = compilerContext(PATH_IDENTIFIER)

        val result = recommender.updateOrRemoveElement(context, layoutElement)!!

        assertThat(result.mainText).isEqualTo(H1_TEXT)
        assertThat(result.categoryPageIdentifier).isEqualTo(PATH_IDENTIFIER)
    }

    @Test
    fun `updateOrRemoveElement returns banner for C3 product type page`() {
        val context = compilerContext(PATH_IDENTIFIER, productType = "blanket")

        val result = recommender.updateOrRemoveElement(context, layoutElement)!!

        assertThat(result.mainText).isEqualTo(H1_TEXT)
        assertThat(result.descriptionText).isEqualTo(DEFAULT_DESCRIPTION)
        assertThat(result.categoryPageIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(result.placement).isEqualTo(LayoutElement.Placement.BELOW_BREADCRUMB)
    }

    @Test
    fun `updateOrRemoveElement uses AI subtitle when available`() {
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(PATH_IDENTIFIER, LocaleKey.ENGLISH)
        } returns GetCategoryPageAiContentResponse(subtitleAiText = AI_SUBTITLE)
        val context = compilerContext(PATH_IDENTIFIER, productType = "blanket")

        val result = recommender.updateOrRemoveElement(context, layoutElement)!!

        assertThat(result.descriptionText).isEqualTo(AI_SUBTITLE)
    }

    @Test
    fun `updateOrRemoveElement falls back to localized description when AI subtitle is absent`() {
        val context = compilerContext(PATH_IDENTIFIER, productType = "blanket")

        val result = recommender.updateOrRemoveElement(context, layoutElement)!!

        assertThat(result.descriptionText).isEqualTo(DEFAULT_DESCRIPTION)
    }

    @Test
    fun `updateOrRemoveElement returns null for real C4 when C4 nodes setting is disabled`() {
        val context = compilerContext("$PATH_IDENTIFIER|throw_blankets")

        assertThat(recommender.updateOrRemoveElement(context, layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns banner for real C4 when C4 nodes setting is enabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        val context = compilerContext("$PATH_IDENTIFIER|throw_blankets")

        assertThat(recommender.updateOrRemoveElement(context, layoutElement)).isNotNull()
    }

    @Test
    fun `updateOrRemoveElement includes product type filter key`() {
        productTypeFilterKeyResolver.filterKey = PRODUCT_TYPE_FILTER_KEY
        val context = compilerContext(PATH_IDENTIFIER, productType = "blanket")
        val filterKeysInvocations = mutableListOf<List<String>>()
        every {
            categoryMetaTagsFetcher.getCategoryMetadata(
                filterKeys = capture(filterKeysInvocations),
                localeKey = LocaleKey.ENGLISH,
                navigationTree = categoryTree,
            )
        } returns mockk(relaxed = true)

        recommender.updateOrRemoveElement(context, layoutElement)

        assertThat(productTypeFilterKeyResolver.invocations).containsExactly(
            NAVIGATION_PATH to "blanket",
        )
        assertThat(filterKeysInvocations.single()).containsExactly(
            PRODUCT_TYPE_FILTER_KEY,
            NAVIGATION_PATH_PREFIX + NAVIGATION_PATH,
        )
    }

    @Test
    fun `finalAdjustment returns null when C4 hero product collage is present`() {
        val header = headerBannerData()
        assertThat(
            recommender.finalAdjustment(
                context = compilerContext(PATH_IDENTIFIER, productType = "blanket"),
                ownData = header,
                allRecommenderData = listOf(header, c4HeroBannerData()),
            ),
        ).isNull()
    }

    @Test
    fun `finalAdjustment returns ownData when C4 hero product collage is absent`() {
        val header = headerBannerData()
        assertThat(
            recommender.finalAdjustment(
                context = compilerContext(PATH_IDENTIFIER, productType = "blanket"),
                ownData = header,
                allRecommenderData = listOf(header, breadcrumbData()),
            ),
        ).isSameAs(header)
    }

    private fun compilerContext(
        pathIdentifier: String,
        productType: String? = null,
    ): TestLayoutCompilerContext {
        return TestLayoutCompilerContext(
            categoryTree = categoryTree,
            request = CategoryPageLayoutRequest(
                pathIdentifier = pathIdentifier,
                productType = productType,
            ),
            sessionData = sessionData,
        )
    }

    private fun buildCategoryTree(): CategoryTree {
        val c4Category = Category(
            name = "Throw Blankets",
            urlId = "Throw Blankets",
            pathIdentifier = "$PATH_IDENTIFIER|throw_blankets",
            treeLevel = 4,
            isProductBased = true,
        )
        val c3Category = Category(
            name = "Blankets & Duvets",
            urlId = "Blankets & Duvets",
            pathIdentifier = PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
            nodeDataType = Category.NodeDataType.CATEGORY,
            subCategories = listOf(c4Category),
        )
        val c2Category = Category(
            name = "Bedding",
            urlId = "Bedding",
            pathIdentifier = "home_living|bedding",
            treeLevel = 2,
            isProductBased = true,
            subCategories = listOf(c3Category),
        )
        val c1Category = Category(
            name = "Home & Living",
            urlId = "Home & Living",
            pathIdentifier = "home_living",
            treeLevel = 1,
            isProductBased = true,
            subCategories = listOf(c2Category),
        )
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = listOf(c1Category),
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }

    private fun headerBannerData(): LayoutElementRecommenderDataInterface = LayoutElementRecommenderData(
        layoutElement = LayoutElement(
            type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_HEADER_BANNER,
        ),
        layoutElementIdentifier = null,
        layoutElementRecommenderClassName = "LoggedOutCategoryPageHeaderBanner",
    )

    private fun c4HeroBannerData(): RecommenderData = LayoutElementRecommenderData(
        layoutElement = LayoutElement(
            type = LayoutElement.Type.MARKETING_BANNER,
            placement = LayoutElement.Placement.ABOVE_TITLE,
            onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER,
        ),
        layoutElementIdentifier = null,
        layoutElementRecommenderClassName = "LoggedOutCategoryC4HeroBannerRecommender",
    )

    private fun breadcrumbData(): RecommenderData = LayoutElementRecommenderData(
        layoutElement = LayoutElement(
            type = LayoutElement.Type.BREADCRUMB,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_BREADCRUMB,
        ),
        layoutElementIdentifier = null,
        layoutElementRecommenderClassName = "LoggedOutCategoryPageBreadcrumb",
    )

    private class TestLayoutCompilerContext(
        override val categoryTree: CategoryTree,
        request: CategoryPageLayoutRequest,
        override val sessionData: SessionData,
    ) : UnimplementedLayoutCompilerContext() {
        override val navigationTree: CategoryTree = categoryTree
        override val localeKey: LocaleKey = LocaleKey.ENGLISH

        init {
            setRequest(request)
        }
    }
}
