package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryTree
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.SessionData
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.layout.LayoutSetting
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.settings.FakeSettings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C1_PATH_IDENTIFIER = "home_living"
private const val C2_PATH_IDENTIFIER = "home_living|bedding"
private const val C3_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets"
private const val C3_BANNER_IMAGE_URL = "https://cdn.faire.com/c3-hero.jpg"
private const val C2_H1 = "Wholesale bedding"
private const val C3_H1 = "Wholesale blankets & duvets"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryC2AndC3HeaderBannerRecommenderTest {
    private val categoryMetaTagsFetcher = mockk<CategoryMetaTagsFetcher>(relaxed = true)
    private val stringTranslator = FakeEnglishStringTranslator()
    private val settings = FakeSettings.create(definitions = setOf(LayoutSetting))
    private val loggedOutCategoryBannerHelper = LoggedOutCategoryBannerHelper(settings)
    private val categoryTree = buildCategoryTree()
    private val sessionData = FakeLoggedOutSessionData

    private val recommender = LoggedOutCategoryC2AndC3HeaderBannerRecommender(
        categoryMetaTagsFetcher = categoryMetaTagsFetcher,
        stringTranslator = stringTranslator,
        loggedOutCategoryBannerHelper = loggedOutCategoryBannerHelper,
    )

    private val layoutElement = LayoutElement(
        type = LayoutElement.Type.MARKETING_BANNER,
        placement = LayoutElement.Placement.ABOVE_TITLE,
        onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_HEADER_BANNER,
    )

    @BeforeEach
    fun setUp() {
        settings.reset()
        every { categoryMetaTagsFetcher.getH1(any()) } returns C2_H1
    }

    @Test
    fun `recommend returns an above-title marketing banner`() {
        val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements).hasSize(1)
        with(elements.single()) {
            assertThat(type).isEqualTo(LayoutElement.Type.MARKETING_BANNER)
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_HEADER_BANNER)
        }
    }

    @Test
    fun `updateOrRemoveElement fills C2 marketing banner`() {
        val result = recommender.updateOrRemoveElement(compilerContext(C2_PATH_IDENTIFIER), layoutElement)!!

        with(result) {
            assertThat(categoryPageIdentifier).isEqualTo(C2_PATH_IDENTIFIER)
            assertThat(mainText).isEqualTo(C2_H1)
            assertThat(descriptionText).isEqualTo("Discover unique wholesale bedding for every store’s style")
            assertThat(backgroundColor).isNotEmpty()
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C2_HEADER_BANNER)
            assertThat(images).isEmpty()
        }
    }

    @Test
    fun `updateOrRemoveElement fills C3 marketing banner`() {
        every { categoryMetaTagsFetcher.getH1(any()) } returns C3_H1

        val result = recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)!!

        with(result) {
            assertThat(categoryPageIdentifier).isEqualTo(C3_PATH_IDENTIFIER)
            assertThat(mainText).isEqualTo(C3_H1)
            assertThat(descriptionText)
                .isEqualTo("Discover unique wholesale blankets & duvets for every store’s style")
            assertThat(backgroundColor).isNotEmpty()
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C3_HEADER_BANNER)
            assertThat(images).containsExactly(
                Image(
                    url = C3_BANNER_IMAGE_URL,
                    altText = "Blankets & Duvets",
                ),
            )
        }
    }

    @Test
    fun `updateOrRemoveElement returns null for C1 and C3 product type pages`() {
        assertThat(recommender.updateOrRemoveElement(compilerContext(C1_PATH_IDENTIFIER), layoutElement)).isNull()
        assertThat(
            recommender.updateOrRemoveElement(
                compilerContext(C3_PATH_IDENTIFIER, productType = "blanket"),
                layoutElement,
            ),
        ).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for C3 when hero setting is off`() {
        settings.writeSingleValue(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, false)

        assertThat(recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)).isNull()
        assertThat(recommender.updateOrRemoveElement(compilerContext(C2_PATH_IDENTIFIER), layoutElement)).isNotNull()
    }

    @Test
    fun `updateOrRemoveElement records assignment for C3 and not for C2`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }

        assertThat(recommender.updateOrRemoveElement(compilerContext(C2_PATH_IDENTIFIER), layoutElement)).isNotNull()
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)

        assertThat(recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)).isNotNull()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, sessionData)
    }

    @Test
    fun `updateOrRemoveElement records control assignment when C3 hero is off`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }

        assertThat(recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)).isNull()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005, sessionData)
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
        val blankets = Category(
            name = "Blankets & Duvets",
            urlId = "Blankets & Duvets",
            pathIdentifier = C3_PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
            nodeDataType = Category.NodeDataType.CATEGORY,
            images = listOf(
                Image(
                    url = C3_BANNER_IMAGE_URL,
                    tags = listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG),
                ),
            ),
        )
        val bedding = Category(
            name = "Bedding",
            urlId = "Bedding",
            pathIdentifier = C2_PATH_IDENTIFIER,
            treeLevel = 2,
            isProductBased = true,
            subCategories = listOf(blankets),
        )
        val homeLiving = Category(
            name = "Home & Living",
            urlId = "Home & Living",
            pathIdentifier = C1_PATH_IDENTIFIER,
            treeLevel = 1,
            isProductBased = true,
            subCategories = listOf(bedding),
        )
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = listOf(homeLiving),
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }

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
