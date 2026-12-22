package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.category.CategoryTree
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.SessionData
import com.faire.layout.FixedLocaleKeyProvider
import com.faire.layout.LayoutSetting
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005
import com.faire.layout.LayoutSetting.ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.seo.GetCategoryPageAiContentResponse
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import com.faire.seo.ProductTypeDisplayNameResolver
import com.faire.seo.RecordingProductTypeFilterKeyResolver
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.settings.FakeSettings
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C1_PATH_IDENTIFIER = "home_living"
private const val C2_PATH_IDENTIFIER = "home_living|bedding"
private const val C3_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets"
private const val PRODUCT_TYPE = "blanket"
private const val PRODUCT_TYPE_IMAGES_PATH_IDENTIFIER = "$C3_PATH_IDENTIFIER|$PRODUCT_TYPE"
private const val C4_PATH_IDENTIFIER = "home_living|bedding|blankets_duvets|weighted_blankets"
private const val ATTRIBUTE_NAME_SLUG = "ruffled"
private const val C4_H1 = "Wholesale blankets"
private const val PRODUCT_TYPE_FILTER_KEY = "taxonomy_type:BLANKET"
private const val AI_SUBTITLE = "AI-powered wholesale blankets"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryC4HeroBannerRecommenderTest {
    private val categoryMetaTagsFetcher = mockk<CategoryMetaTagsFetcher>(relaxed = true)
    private val productTypeFilterKeyResolver = RecordingProductTypeFilterKeyResolver()
    private val settings = FakeSettings.create(definitions = setOf(LayoutSetting))
    private val loggedOutCategoryBannerHelper = LoggedOutCategoryBannerHelper(settings)
    private val stringTranslator = FakeEnglishStringTranslator()
    private val loggedOutCategoryPageAiContentCache = mockk<LoggedOutCategoryPageAiContentCache>(relaxed = true)
    private val localeKeyProvider = FixedLocaleKeyProvider()
    private val productTypeDisplayNameResolver = mockk<ProductTypeDisplayNameResolver>()
    private val imagesResolver = mockk<LoggedOutC4HeroProductCollageImagesResolver>()
    private val c4CategoryTreeNodesVisibilityResolver = mockk<C4CategoryTreeNodesVisibilityResolver>()
    private val categoryTree = buildCategoryTree()
    private val sessionData = FakeLoggedOutSessionData

    private val recommender = recommender(localeKeyProvider)

    private val layoutElement = LayoutElement(
        type = LayoutElement.Type.MARKETING_BANNER,
        placement = LayoutElement.Placement.ABOVE_TITLE,
        onClickEventName = OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER,
    )

    @BeforeEach
    fun setUp() {
        settings.reset()
        productTypeFilterKeyResolver.clearInvocationsAndFilterKey()
        every { categoryMetaTagsFetcher.getH1(any()) } returns C4_H1
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(C3_PATH_IDENTIFIER, LocaleKey.ENGLISH)
        } returns null
        every { productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(any(), any(), any()) } returns null
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(C4_PATH_IDENTIFIER, LocaleKey.ENGLISH)
        } returns null
        every { imagesResolver.resolve(any()) } returns collageImages(12)
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns true
    }

    @Test
    fun `recommend returns an above-title marketing banner`() {
        val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements).hasSize(1)
        with(elements.single()) {
            assertThat(type).isEqualTo(LayoutElement.Type.MARKETING_BANNER)
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER)
        }
    }

    @Test
    fun `updateOrRemoveElement fills product collage marketing banner`() {
        val result = recommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE),
            layoutElement,
        )!!

        with(result) {
            assertThat(categoryPageIdentifier).isEqualTo(C3_PATH_IDENTIFIER)
            assertThat(mainText).isEqualTo(C4_H1)
            assertThat(descriptionText).isEqualTo("Discover unique wholesale blanket for every store’s style")
            assertThat(backgroundColor).isEqualTo("#EDECE2")
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER)
            assertThat(images).containsExactlyElementsOf(collageImages(12))
            assertThat(images.map { it.type }).containsOnly(null)
        }
    }

    @Test
    fun `updateOrRemoveElement uses AI subtitle when available`() {
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(C3_PATH_IDENTIFIER, LocaleKey.ENGLISH)
        } returns GetCategoryPageAiContentResponse(subtitleAiText = AI_SUBTITLE)

        val result = recommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE),
            layoutElement,
        )!!

        assertThat(result.descriptionText).isEqualTo(AI_SUBTITLE)
    }

    @Test
    fun `updateOrRemoveElement uses product type display name in description`() {
        every {
            productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(
                C3_PATH_IDENTIFIER,
                PRODUCT_TYPE,
                LocaleKey.ENGLISH,
            )
        } returns "Throw Blanket"

        val result = recommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE),
            layoutElement,
        )!!

        assertThat(result.descriptionText)
            .isEqualTo("Discover unique wholesale throw blanket for every store’s style")
    }

    @Test
    fun `updateOrRemoveElement uses slug with spaces when product type is not found`() {
        val result = recommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, "Throw-Blanket"),
            layoutElement,
        )!!

        assertThat(result.descriptionText)
            .isEqualTo("Discover unique wholesale throw blanket for every store’s style")
    }

    @Test
    fun `updateOrRemoveElement keeps acronyms uppercase in product type display name`() {
        every {
            productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(
                C3_PATH_IDENTIFIER,
                PRODUCT_TYPE,
                LocaleKey.ENGLISH,
            )
        } returns "DIY Blanket"

        val result = recommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE),
            layoutElement,
        )!!

        assertThat(result.descriptionText)
            .isEqualTo("Discover unique wholesale DIY blanket for every store’s style")
    }

    @Test
    fun `updateOrRemoveElement keeps German product type display name capitalized`() {
        val germanRecommender = recommender(FixedLocaleKeyProvider(LocaleKey.GERMAN))
        every {
            loggedOutCategoryPageAiContentCache.getAiContent(C3_PATH_IDENTIFIER, LocaleKey.GERMAN)
        } returns null
        every {
            productTypeDisplayNameResolver.getProductTypeDisplayNameForSlug(
                C3_PATH_IDENTIFIER,
                PRODUCT_TYPE,
                LocaleKey.GERMAN,
            )
        } returns "Kuscheldecke"

        val result = germanRecommender.updateOrRemoveElement(
            compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE),
            layoutElement,
        )!!

        assertThat(result.descriptionText)
            .isEqualTo("Discover unique wholesale Kuscheldecke for every store’s style")
    }

    @Test
    fun `updateOrRemoveElement includes product type filter key`() {
        productTypeFilterKeyResolver.filterKey = PRODUCT_TYPE_FILTER_KEY
        val filterKeysInvocations = mutableListOf<List<String>>()
        every {
            categoryMetaTagsFetcher.getCategoryMetadata(
                filterKeys = capture(filterKeysInvocations),
                localeKey = LocaleKey.ENGLISH,
                navigationTree = categoryTree,
            )
        } returns mockk(relaxed = true)

        recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement)

        assertThat(productTypeFilterKeyResolver.invocations).containsExactly(
            "Home & Living|Bedding|Blankets & Duvets" to PRODUCT_TYPE,
        )
        assertThat(filterKeysInvocations.single()).containsExactly(
            PRODUCT_TYPE_FILTER_KEY,
            NAVIGATION_PATH_PREFIX + "Home & Living|Bedding|Blankets & Duvets",
        )
    }

    @Test
    fun `updateOrRemoveElement returns null below twelve images`() {
        every { imagesResolver.resolve(PRODUCT_TYPE_IMAGES_PATH_IDENTIFIER) } returns collageImages(11)

        assertThat(
            recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement),
        ).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for C1 C2 and general C3`() {
        assertThat(recommender.updateOrRemoveElement(compilerContext(C1_PATH_IDENTIFIER), layoutElement)).isNull()
        assertThat(recommender.updateOrRemoveElement(compilerContext(C2_PATH_IDENTIFIER), layoutElement)).isNull()
        assertThat(recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when setting is off`() {
        settings.writeSingleValue(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, false)

        assertThat(
            recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement),
        ).isNull()
    }

    @Test
    fun `updateOrRemoveElement records assignment when collage is shown`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }

        assertThat(
            recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement),
        ).isNotNull()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, sessionData)
    }

    @Test
    fun `updateOrRemoveElement records assignment for product type page with twelve images including control`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }

        assertThat(recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER), layoutElement)).isNull()
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023)

        assertThat(
            recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement),
        ).isNull()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, sessionData)
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C3_HERO_BANNER_261005)
    }

    @Test
    fun `updateOrRemoveElement does not record assignment when images are below the floor`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
        every { imagesResolver.resolve(PRODUCT_TYPE_IMAGES_PATH_IDENTIFIER) } returns collageImages(11)

        assertThat(
            recommender.updateOrRemoveElement(compilerContext(C3_PATH_IDENTIFIER, PRODUCT_TYPE), layoutElement),
        ).isNull()
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023)
    }

    @Test
    fun `updateOrRemoveElement fills product collage marketing banner for C4`() {
        val result = recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)!!

        with(result) {
            assertThat(categoryPageIdentifier).isEqualTo(C4_PATH_IDENTIFIER)
            assertThat(mainText).isEqualTo(C4_H1)
            assertThat(descriptionText)
                .isEqualTo("Discover unique wholesale weighted blankets for every store’s style")
            assertThat(backgroundColor).isEqualTo("#EDECE2")
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_C4_HEADER_BANNER)
            assertThat(images).containsExactlyElementsOf(collageImages(12))
        }
        assertThat(productTypeFilterKeyResolver.invocations).isEmpty()
    }

    @Test
    fun `updateOrRemoveElement looks up C4 images by the C4 path identifier`() {
        every { imagesResolver.resolve(C4_PATH_IDENTIFIER) } returns collageImages(11)

        assertThat(recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for C4 when ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023 is off`() {
        settings.writeSingleValue(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, false)

        assertThat(recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement records assignment for C4 with twelve images including control`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ZERO_PERCENT
            }
        }

        assertThat(recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)).isNull()
        settings.assertAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023, sessionData)
    }

    @Test
    fun `updateOrRemoveElement does not record assignment for C4 when images are below the floor`() {
        settings.writeConfiguration(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }
        every { imagesResolver.resolve(C4_PATH_IDENTIFIER) } returns collageImages(11)

        assertThat(recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)).isNull()
        settings.assertNoAssignments(ENABLE_LOGGED_OUT_C4_HERO_PRODUCT_GRID_261023)
    }

    @Test
    fun `updateOrRemoveElement returns null for C4 when C4 category tree nodes are disabled`() {
        every { c4CategoryTreeNodesVisibilityResolver.isEnabled() } returns false

        assertThat(recommender.updateOrRemoveElement(compilerContext(C4_PATH_IDENTIFIER), layoutElement)).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null for attribute-name page`() {
        assertThat(
            recommender.updateOrRemoveElement(
                compilerContext(C4_PATH_IDENTIFIER, attributeNameSlug = ATTRIBUTE_NAME_SLUG),
                layoutElement,
            ),
        ).isNull()
    }

    private fun recommender(localeKeyProvider: FixedLocaleKeyProvider): LoggedOutCategoryC4HeroBannerRecommender {
        return LoggedOutCategoryC4HeroBannerRecommender(
            categoryMetaTagsFetcher = categoryMetaTagsFetcher,
            productTypeFilterKeyResolver = productTypeFilterKeyResolver,
            loggedOutCategoryBannerHelper = loggedOutCategoryBannerHelper,
            stringTranslator = stringTranslator,
            loggedOutCategoryPageAiContentCache = loggedOutCategoryPageAiContentCache,
            localeKeyProvider = localeKeyProvider,
            productTypeDisplayNameResolver = productTypeDisplayNameResolver,
            loggedOutC4HeroProductCollageImagesResolver = imagesResolver,
            c4CategoryTreeNodesVisibilityResolver = c4CategoryTreeNodesVisibilityResolver,
        )
    }

    private fun compilerContext(
        pathIdentifier: String,
        productType: String? = null,
        attributeNameSlug: String? = null,
    ): TestLayoutCompilerContext {
        return TestLayoutCompilerContext(
            categoryTree = categoryTree,
            request = CategoryPageLayoutRequest(
                pathIdentifier = pathIdentifier,
                productType = productType,
                attributeNameSlug = attributeNameSlug,
            ),
            sessionData = sessionData,
        )
    }

    private fun collageImages(count: Int): List<Image> {
        return (1..count).map { index ->
            Image(
                url = "https://cdn.faire.com/c4-hero-$index.jpg",
                altText = "Hero $index",
            )
        }
    }

    private fun buildCategoryTree(): CategoryTree {
        val weightedBlankets = Category(
            name = "Weighted Blankets",
            urlId = "Weighted Blankets",
            pathIdentifier = C4_PATH_IDENTIFIER,
            treeLevel = 4,
            isProductBased = true,
            nodeDataType = Category.NodeDataType.CATEGORY,
        )
        val blankets = Category(
            name = "Blankets & Duvets",
            urlId = "Blankets & Duvets",
            pathIdentifier = C3_PATH_IDENTIFIER,
            treeLevel = 3,
            isProductBased = true,
            nodeDataType = Category.NodeDataType.CATEGORY,
            subCategories = listOf(weightedBlankets),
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
