package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.EAT_BETTER
import com.faire.category.CategoryPathIdentifiers.FAIR_TRADE_FEDERATION
import com.faire.category.CategoryPathIdentifiers.MADE_IN_ITALY
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender.Companion.FAIR_TRADE_FEDERATION_BACKGROUND_MOBILE_IMAGE_URL
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender.Companion.FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender.Companion.FAIR_TRADE_FEDERATION_BACKGROUND_XLARGE_IMAGE_URL
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender.Companion.FAIR_TRADE_FEDERATION_TITLE_ICON
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender.Companion.MADE_IN_ITALY_BACKGROUND_IMAGE_URL
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.languages.Language
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageCommunityCategoryBannerLayoutGlobalRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        anonymousUserTester = anonymousUserTesterFactory.create()
        seedCategoryPagePathIdentifiers()
        settingsMutator.writeSingleValue(
            CATEGORY_PAGE_LAYOUT_CONFIGURATION,
            mapOf(
                C1_DEFAULT to listOf(),
                C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS to listOf(),
                FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier() to listOf(),
                MADE_IN_ITALY.toSnakeCaseIdentifier() to listOf(),
                EAT_BETTER.toSnakeCaseIdentifier() to listOf(),
            ),
        )
        runCategoryPageGlobalLayoutCalculator()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check content of community category banner`() {
        addCategoryImages(FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier())

        with(retailerUser.getCommunityCategoryBanner(FAIR_TRADE_FEDERATION)!!) {
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo("category_page_global_community_category_banner")
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.CATEGORY_PAGE)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(pageVariant).isEqualTo(LayoutElement.PageVariant.ALL)
            assertThat(mainText).isEqualTo("Fair Trade Federation")
            assertThat(descriptionText).isEqualTo("Explore our vibrant community of brands committed to the principles of fair trade.")
            assertThat(ctaText).isEqualTo("Fair Trade Principles")
            assertThat(ctaLink).isEqualTo("https://www.fairtradefederation.org/fair-trade-federation-principles")
            assertThat(backgroundColor).isEqualTo("#9B5A3F")
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(ctaTextColor).isEqualTo("#FFFFFF")
            assertThat(titleIcon!!.url!!).isEqualTo(FAIR_TRADE_FEDERATION_TITLE_ICON)
            assertThat(images.map { it.url!! to it.type!! }).isEqualTo(
                listOf(
                    FAIR_TRADE_FEDERATION_BACKGROUND_XLARGE_IMAGE_URL to Image.Type.XLARGE_DESKTOP,
                    FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL to Image.Type.DESKTOP,
                    FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL to Image.Type.TABLET,
                    FAIR_TRADE_FEDERATION_BACKGROUND_MOBILE_IMAGE_URL to Image.Type.MOBILE,
                ),
            )
        }

        val frenchRetailerUser = retailerUserTesterFactory.create(language = Language.FRA)
        stringTranslator.localized(LocaleKey.FRENCH) {
            with(frenchRetailerUser.getCommunityCategoryBanner(FAIR_TRADE_FEDERATION)!!) {
                assertThat(mainText).isEqualTo(get("layout.category_page_faire_trade_federation.title"))
                assertThat(descriptionText).isEqualTo(get("layout.category_page_faire_trade_federation.description"))
                assertThat(ctaText).isEqualTo(get("layout.category_page_faire_trade_federation.cta"))
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check content of community category banner 2`() {
        addCategoryImages(FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier())

        with(retailerUser.getCommunityCategoryBanner(FAIR_TRADE_FEDERATION)!!) {
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(type).isEqualTo(LayoutElement.Type.COMMUNITY_CATEGORY_BANNER)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `no community banner on EAT_BETTER page`() {
        addCategoryImages(EAT_BETTER.toSnakeCaseIdentifier())
        assertThat(retailerUser.getCommunityCategoryBanner(EAT_BETTER.toSnakeCaseIdentifier())).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check content of made in italy banner`() {
        with(retailerUser.getCommunityCategoryBanner(MADE_IN_ITALY.toSnakeCaseIdentifier())!!) {
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo("category_page_global_community_category_banner")
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.CATEGORY_PAGE)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(pageVariant).isEqualTo(LayoutElement.PageVariant.ALL)
            assertThat(mainText).isEqualTo("Made in Italy")
            assertThat(descriptionText).contains("Discover authentic Italian brands")
            assertThat(descriptionText).contains("Italian Trade Agency")
            assertThat(backgroundColor).isEqualTo("#000000")
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(descriptionTextColor).isEqualTo("#FFFFFF")
            assertThat(titleIcon).isNull()
            assertThat(images.map { it.url!! to it.type!! }).isEqualTo(
                listOf(
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.XLARGE_DESKTOP,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.DESKTOP,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.TABLET,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.MOBILE,
                ),
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check made in italy banner localization`() {
        val frenchRetailerUser = retailerUserTesterFactory.create(language = Language.FRA)
        stringTranslator.localized(LocaleKey.FRENCH) {
            with(frenchRetailerUser.getCommunityCategoryBanner(MADE_IN_ITALY.toSnakeCaseIdentifier())!!) {
                assertThat(mainText).isEqualTo(get("layout.category_page_made_in_italy.title"))
                assertThat(descriptionText).isEqualTo(get("layout.category_page_made_in_italy.description"))
            }
        }
    }

    @Test
    @Disabled("TODO: Re-enable after logged-out category-page temporary solution is finalized.")
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `community category banner appears on logged out category page for fair trade federation`() {
        addCategoryImages(FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier())

        with(anonymousUserTester.getCommunityCategoryBanner(FAIR_TRADE_FEDERATION)!!) {
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo("category_page_global_community_category_banner")
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(pageVariant).isEqualTo(LayoutElement.PageVariant.ALL)
            assertThat(mainText).isEqualTo("Fair Trade Federation")
            assertThat(descriptionText).isEqualTo("Explore our vibrant community of brands committed to the principles of fair trade.")
            assertThat(ctaText).isEqualTo("Fair Trade Principles")
            assertThat(ctaLink).isEqualTo("https://www.fairtradefederation.org/fair-trade-federation-principles")
            assertThat(backgroundColor).isEqualTo("#9B5A3F")
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(ctaTextColor).isEqualTo("#FFFFFF")
            assertThat(titleIcon!!.url!!).isEqualTo(FAIR_TRADE_FEDERATION_TITLE_ICON)
            assertThat(images.map { it.url!! to it.type!! }).isEqualTo(
                listOf(
                    FAIR_TRADE_FEDERATION_BACKGROUND_XLARGE_IMAGE_URL to Image.Type.XLARGE_DESKTOP,
                    FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL to Image.Type.DESKTOP,
                    FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL to Image.Type.TABLET,
                    FAIR_TRADE_FEDERATION_BACKGROUND_MOBILE_IMAGE_URL to Image.Type.MOBILE,
                ),
            )
        }
    }

    @Test
    @Disabled("TODO: Re-enable after logged-out category-page temporary solution is finalized.")
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `community category banner appears on logged out category page for made in italy`() {
        with(anonymousUserTester.getCommunityCategoryBanner(MADE_IN_ITALY.toSnakeCaseIdentifier())!!) {
            assertThat(placement).isEqualTo(LayoutElement.Placement.ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo("category_page_global_community_category_banner")
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(pageVariant).isEqualTo(LayoutElement.PageVariant.ALL)
            assertThat(mainText).isEqualTo("Made in Italy")
            assertThat(descriptionText).contains("Discover authentic Italian brands")
            assertThat(descriptionText).contains("Italian Trade Agency")
            assertThat(backgroundColor).isEqualTo("#000000")
            assertThat(mainTextColor).isEqualTo("#FFFFFF")
            assertThat(descriptionTextColor).isEqualTo("#FFFFFF")
            assertThat(titleIcon).isNull()
            assertThat(images.map { it.url!! to it.type!! }).isEqualTo(
                listOf(
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.XLARGE_DESKTOP,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.DESKTOP,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.TABLET,
                    MADE_IN_ITALY_BACKGROUND_IMAGE_URL to Image.Type.MOBILE,
                ),
            )
        }
    }

    private fun runCategoryPageGlobalLayoutCalculator() {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    private fun addCategoryImages(pathIdentifier: String) {
        val node = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = pathIdentifier,
        )
        val images = setOf(
            testSetupHelper.createImage(type = Image.Type.DESKTOP),
            testSetupHelper.createImage(type = Image.Type.MOBILE),
        )
        testSetupHelper.serviceEventFixture.updateCategoryTreeNode(node.token) { event ->
            event.copy(images = images)
        }
    }

    private fun seedCategoryPagePathIdentifiers() {
        listOf(
            FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier(),
            MADE_IN_ITALY.toSnakeCaseIdentifier(),
            EAT_BETTER.toSnakeCaseIdentifier(),
        ).forEach { pathIdentifier ->
            testSetupHelper.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = pathIdentifier,
            )
            testSetupHelper.createNavigationTreeNode(
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                pathIdentifier = pathIdentifier,
                displayName = pathIdentifier,
                filters = setOf(),
            )
        }
    }
}

private fun RetailerUserTester.getCommunityCategoryBanner(pathIdentifier: String): LayoutElement? {
    val normalizedPathIdentifier = normalizeCategoryPathIdentifier(pathIdentifier)
    return this.getCategoryPageLayout(
        CategoryPageLayoutRequest(
            pathIdentifier = normalizedPathIdentifier,
            pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
        ),
    ).layoutElements.firstOrNull { it.type == LayoutElement.Type.COMMUNITY_CATEGORY_BANNER }
}

private fun AnonymousUserTester.getCommunityCategoryBanner(pathIdentifier: String): LayoutElement? {
    val normalizedPathIdentifier = normalizeCategoryPathIdentifier(pathIdentifier)
    return this.getCategoryPageLayout(
        CategoryPageLayoutRequest(
            pathIdentifier = normalizedPathIdentifier,
            pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
        ),
    ).layoutElements.firstOrNull { it.type == LayoutElement.Type.COMMUNITY_CATEGORY_BANNER }
}

private fun normalizeCategoryPathIdentifier(pathIdentifier: String): String {
    return if (pathIdentifier.contains("|") || pathIdentifier.contains("_")) {
        pathIdentifier
    } else {
        pathIdentifier.toSnakeCaseIdentifier()
    }
}
