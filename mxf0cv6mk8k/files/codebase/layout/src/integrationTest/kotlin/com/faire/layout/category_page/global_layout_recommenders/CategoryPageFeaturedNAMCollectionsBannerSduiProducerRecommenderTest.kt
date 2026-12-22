package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.LADY_AND_LARDER
import com.faire.category.CategoryPathIdentifiers.PRISM_BOUTIQUE
import com.faire.category.CategoryPathIdentifiers.RANCHO_DIAZ
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.CategoryPageLayoutFetcher
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.ViewLayout
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private val RANCHO_DIAZ_DESKTOP_URL = "$FASTLY_CDN_BASE_URL/e384d224914c7dd344af4b59c28a31cfabc2459b40ddbcb65c8635100b23acf3.png"
private val RANCHO_DIAZ_MOBILE_URL = "$FASTLY_CDN_BASE_URL/166cabe39df8ea904160c6d1180b2c5d37c59096dd3d2900f73cec0b6bc64fa8.png"
private val LADY_AND_LARDER_DESKTOP_URL = "$FASTLY_CDN_BASE_URL/da3a809c4abc85a46fc3f5c02d2a2197bf6959b98f0f51134c28e9debaf0cd98.png"
private val LADY_AND_LARDER_MOBILE_URL = "$FASTLY_CDN_BASE_URL/cd1c21ecea8e3c9585f76e39d3addb81ad668f2b2b3db7d3884a80389243c161.png"
private val PRISM_BOUTIQUE_DESKTOP_URL = "$FASTLY_CDN_BASE_URL/46a37c078dafdab89cd7093935772597a850af2c4df2f4c232098e05999eebaa.png"
private val PRISM_BOUTIQUE_MOBILE_URL = "$FASTLY_CDN_BASE_URL/8be1a89445486d503bd0db0dd448dfd4f86227081728fc2a9b3f8bdd86d130b8.png"

/**
 * Integration tests for [CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender],
 * driving it through the real category-page SDUI fetch.
 *
 * This is deliberately not a legacy-vs-modern parity test: fetching this banner via
 * [CategoryPageLayoutFetcher.getSDUIPage] exercises two pre-existing gaps unrelated to this
 * migration — the compiler applies no legacy platform filter once any
 * [com.faire.layout_compiler.ComponentProducerRecommender] is bound alongside legacy recommenders
 * on the same compiler, and
 * [com.faire.layout.server_driven_ui_converters.components.SDUIBannerComponentConverter] never maps
 * legacy [com.faire.proto.data.LayoutElement.backgroundImage] into `BannerComponent.images` for
 * non-split banner types — so a full-page diff against the legacy control arm is unreliable here.
 * This class instead asserts the modern recommender's own output directly.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_CONVERSION)
internal class CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var categoryPageLayoutFetcher: CategoryPageLayoutFetcher

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailer = retailerUserTesterFactory.create()
        seedNamCollectionsCategories()
        settingsMutator.writeSingleValue(
            CATEGORY_PAGE_LAYOUT_CONFIGURATION,
            mapOf(
                C1_DEFAULT to listOf(),
                C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS to listOf(),
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("params")
    fun `renders the featured NAM collections banner - web`(
        pathIdentifier: String,
        componentName: String,
        desktopUrl: String,
        mobileUrl: String,
    ) {
        val component = fetchBannerComponent(pathIdentifier, componentName, isMobile = false)

        assertThat(component.bannerComponent!!.images).containsExactly(
            Image(url = desktopUrl, type = Image.Type.XLARGE_DESKTOP, width = 1440L, height = 320L),
            Image(url = desktopUrl, type = Image.Type.DESKTOP, width = 1024L, height = 228L),
            Image(url = desktopUrl, type = Image.Type.TABLET, width = 768L, height = 171L),
            Image(url = mobileUrl, type = Image.Type.MOBILE, width = 375L, height = 200L),
        )
    }

    @ParameterizedTest
    @MethodSource("params")
    fun `renders the featured NAM collections banner - mobile`(
        pathIdentifier: String,
        componentName: String,
        @Suppress("UNUSED_PARAMETER") desktopUrl: String,
        mobileUrl: String,
    ) {
        val component = fetchBannerComponent(pathIdentifier, componentName, isMobile = true)

        assertThat(component.bannerComponent!!.images).containsExactly(
            Image(url = mobileUrl, width = 1500L, height = 800L),
        )
    }

    private fun fetchBannerComponent(pathIdentifier: String, componentName: String, isMobile: Boolean): Component =
        fetchNAMBannerPage(pathIdentifier, isMobile).getComponentsByName(componentName).single()

    private fun fetchNAMBannerPage(pathIdentifier: String, isMobile: Boolean): ViewLayout {
        val fetch = {
            retailer.inSession {
                categoryPageLayoutFetcher.getSDUIPage(
                    CategoryPageLayoutRequest(
                        pathIdentifier = pathIdentifier,
                        // getSDUIPage() is called directly here, bypassing the WebAction that would
                        // otherwise run the request through CategoryPageLayoutRequestNormalizer; set
                        // pageType explicitly since the normalizer is what would fill it in.
                        pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
                    ),
                    ImpressionsRecorder.generateRequestId(),
                )
            }
        }
        return if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient { fetch() }
        } else {
            actionScopedRequestInformationProvider.asWebBrowser { fetch() }
        }
    }

    private fun seedNamCollectionsCategories() {
        listOf(
            RANCHO_DIAZ.toSnakeCaseIdentifier(),
            LADY_AND_LARDER.toSnakeCaseIdentifier(),
            PRISM_BOUTIQUE.toSnakeCaseIdentifier(),
        ).forEach { pathIdentifier ->
            testSetupHelper.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = pathIdentifier.replace('_', ' '),
            )
            testSetupHelper.createNavigationTreeNode(
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                pathIdentifier = pathIdentifier,
                displayName = pathIdentifier.replace('_', ' '),
                filters = setOf(),
            )
        }
    }

    companion object {
        @JvmStatic
        fun params(): List<Array<Any>> = listOf(
            arrayOf(
                RANCHO_DIAZ.toSnakeCaseIdentifier(),
                "{global_}category_page_${RANCHO_DIAZ.toSnakeCaseIdentifier()}_banner",
                RANCHO_DIAZ_DESKTOP_URL,
                RANCHO_DIAZ_MOBILE_URL,
            ),
            arrayOf(
                LADY_AND_LARDER.toSnakeCaseIdentifier(),
                "{global_}category_page_${LADY_AND_LARDER.toSnakeCaseIdentifier()}_banner",
                LADY_AND_LARDER_DESKTOP_URL,
                LADY_AND_LARDER_MOBILE_URL,
            ),
            arrayOf(
                PRISM_BOUTIQUE.toSnakeCaseIdentifier(),
                "{global_}category_page_${PRISM_BOUTIQUE.toSnakeCaseIdentifier()}_banner",
                PRISM_BOUTIQUE_DESKTOP_URL,
                PRISM_BOUTIQUE_MOBILE_URL,
            ),
        )
    }
}
