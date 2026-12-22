package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.SHOWROOM_CATEGORY_C2_PAGE_TITLE_IMAGE_TAG_PREFIX
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryPageShowroomEntryPointBannerRecommenderTest {
    private val categoryTreeService = mockk<CategoryTreeService>()
    private val apparelPreorderableProductUtils = mockk<ApparelPreorderableProductUtils>()
    private val stringTranslator: StringTranslator = FakeEnglishStringTranslator()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val c4CategoryTreeNodesVisibilityResolver = mockk<C4CategoryTreeNodesVisibilityResolver>()

    private val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)
    private lateinit var categoryTree: CategoryTree

    private lateinit var recommender: LoggedOutCategoryPageShowroomEntryPointBannerRecommender

    @BeforeEach
    fun setUp() {
        categoryTree = buildCategoryTree()
        every { requestInformationProvider.getIfInScope() } returns null
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false
        every { categoryTreeService.getTree() } returns categoryTree
        every { categoryTreeService.getTree(any(), any(), any(), any(), any()) } returns categoryTree
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("women|apparel_2") } returns true
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("women|apparel_2|activewear") } returns true
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("women|apparel_2|activewear|yoga_pants") } returns true
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("home_living|bedding") } returns false
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { urlFactory.categoryPage(CategoryNames.SHOWROOM) } returns
            "https://www.faire.com/category/showroom".toHttpUrl()
        recommender = LoggedOutCategoryPageShowroomEntryPointBannerRecommender(
            categoryTreeService = categoryTreeService,
            apparelPreorderableProductUtils = apparelPreorderableProductUtils,
            stringTranslator = stringTranslator,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            requestInformationProvider = requestInformationProvider,
            c4CategoryTreeNodesVisibilityResolver = c4CategoryTreeNodesVisibilityResolver,
        )
    }

    @Test
    fun `recommend returns placeholders for apparel C2 and C3 when C4 setting is disabled`() {
        val elements = recommender.recommend(calculatorContext)

        assertThat(elements.map { it.categoryPageIdentifier })
            .containsExactlyInAnyOrder("women|apparel_2", "women|apparel_2|activewear")
    }

    @Test
    fun `recommend includes C4 apparel paths when C4 setting is enabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements.map { it.categoryPageIdentifier })
            .contains("women|apparel_2|activewear|yoga_pants")
    }

    @Test
    fun `recommend excludes non-apparel categories`() {
        categoryTree = buildCategoryTree(includeNonApparelC2 = true)
        every { categoryTreeService.getTree() } returns categoryTree
        every { categoryTreeService.getTree(any(), any(), any(), any(), any()) } returns categoryTree
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("home_living|bedding") } returns false

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements.map { it.categoryPageIdentifier })
            .doesNotContain("home_living|bedding")
    }

    @Test
    fun `recommend returns empty list on mobile app`() {
        every { requestInformationProvider.getIfInScope() } returns mockk {
            every { isMobileApp } returns true
        }

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements).isEmpty()
    }

    @Test
    fun `updateOrRemoveElement returns populated banner for apparel C2 page`() {
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = categoryTree,
            request = CategoryPageLayoutRequest(pathIdentifier = "women|apparel_2"),
        )
        val layoutElement = baseLayoutElement("women|apparel_2")

        val result = recommender.updateOrRemoveElement(compilerContext, layoutElement)

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(mainText).isEqualTo(
                stringTranslator.get("showroom.c2_category_page_title_banner.main_text"),
            )
            assertThat(descriptionText).isEqualTo(
                stringTranslator.get("showroom.category_page_title_banner.description_text"),
            )
            assertThat(ctaText).isEqualTo(stringTranslator.get("categories.shop_showroom"))
            assertThat(ctaLink).isEqualTo("/category/showroom")
            assertThat(categoryPathIdentifier).isEqualTo(CategoryPathIdentifiers.SHOWROOM)
            assertThat(images).hasSize(1)
            assertThat(onClickEventName)
                .isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_SHOWROOM_ENTRY_POINT_BANNER)
        }
    }

    @Test
    fun `updateOrRemoveElement returns null for non-apparel category`() {
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = buildCategoryTree(includeNonApparelC2 = true),
            request = CategoryPageLayoutRequest(pathIdentifier = "home_living|bedding"),
        )
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("home_living|bedding") } returns false

        val result = recommender.updateOrRemoveElement(
            compilerContext,
            baseLayoutElement("home_living|bedding"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for C1 apparel page`() {
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = categoryTree,
            request = CategoryPageLayoutRequest(pathIdentifier = "women"),
        )
        every { apparelPreorderableProductUtils.isApparelPathIdentifier("women") } returns true

        val result = recommender.updateOrRemoveElement(compilerContext, baseLayoutElement("women"))

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for missing category`() {
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = categoryTree,
            request = CategoryPageLayoutRequest(pathIdentifier = "women|apparel_2|missing"),
        )

        val result = recommender.updateOrRemoveElement(
            compilerContext,
            baseLayoutElement("women|apparel_2|missing"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for C4 page when C4 setting is disabled`() {
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = categoryTree,
            request = CategoryPageLayoutRequest(pathIdentifier = "women|apparel_2|activewear|yoga_pants"),
        )

        val result = recommender.updateOrRemoveElement(
            compilerContext,
            baseLayoutElement("women|apparel_2|activewear|yoga_pants"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns banner for C4 page when C4 setting is enabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
        val compilerContext = TestLayoutCompilerContext(
            navigationTree = categoryTree,
            request = CategoryPageLayoutRequest(pathIdentifier = "women|apparel_2|activewear|yoga_pants"),
        )

        val result = recommender.updateOrRemoveElement(
            compilerContext,
            baseLayoutElement("women|apparel_2|activewear|yoga_pants"),
        )

        assertThat(result).isNotNull()
        assertThat(result!!.images).isNotEmpty()
    }

    private fun baseLayoutElement(categoryPageIdentifier: String): LayoutElement {
        return LayoutElement(
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            categoryPageIdentifier = categoryPageIdentifier,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            type = LayoutElement.Type.MID_PRICE_POINT_PLUS_PAGE_TITLE,
            platform = LayoutElement.Platform.WEB,
            onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_SHOWROOM_ENTRY_POINT_BANNER,
        )
    }

    private fun buildCategoryTree(includeNonApparelC2: Boolean = false): CategoryTree {
        val c2Image = Image(
            url = "https://cdn.faire.com/test-image.jpg",
            tags = listOf("${SHOWROOM_CATEGORY_C2_PAGE_TITLE_IMAGE_TAG_PREFIX}0"),
        )
        val c4Category = Category(
            pathIdentifier = "women|apparel_2|activewear|yoga_pants",
            treeLevel = 4,
        )
        val c3Category = Category(
            pathIdentifier = "women|apparel_2|activewear",
            treeLevel = 3,
            subCategories = listOf(c4Category),
        )
        val apparelC2Category = Category(
            pathIdentifier = "women|apparel_2",
            treeLevel = 2,
            images = listOf(c2Image),
            subCategories = listOf(c3Category),
        )
        val womenCategory = Category(
            pathIdentifier = "women",
            treeLevel = 1,
            subCategories = listOf(apparelC2Category),
        )
        val generalCategories = if (includeNonApparelC2) {
            listOf(
                womenCategory,
                Category(
                    pathIdentifier = "home_living",
                    treeLevel = 1,
                    subCategories = listOf(
                        Category(
                            pathIdentifier = "home_living|bedding",
                            treeLevel = 2,
                        ),
                    ),
                ),
            )
        } else {
            listOf(womenCategory)
        }
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = generalCategories,
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }

    private class TestLayoutCompilerContext(
        override val navigationTree: CategoryTree,
        request: CategoryPageLayoutRequest,
    ) : UnimplementedLayoutCompilerContext() {
        init {
            setRequest(request)
        }
    }
}
