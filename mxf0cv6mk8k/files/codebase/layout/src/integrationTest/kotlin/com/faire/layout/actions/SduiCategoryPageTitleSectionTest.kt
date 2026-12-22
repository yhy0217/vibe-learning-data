package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getFilterBarMode
import com.faire.layout.server_driven_ui_page_composers.SDUIBrowsePageComposer
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayout
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
/**
 * These tests verify that the title section is correctly displayed or hidden
 * for different category configurations.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class SduiCategoryPageTitleSectionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var sduiBrowsePageComposer: SDUIBrowsePageComposer

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
    }

    /**
     * Helper method to get category page ViewLayout with title section
     */
    private fun getCategoryPageViewLayout(
        pathIdentifier: String,
        layoutElements: List<LayoutElement> = listOf(),
        filterKeys: List<String> = listOf(),
    ): ViewLayout {
        return actionScopedRequestInformationProvider.asWebBrowser {
            retailerUserTester.inSession {
                val request = CategoryPageLayoutRequest(
                    pathIdentifier = pathIdentifier,
                    filterKeys = filterKeys,
                )
                val requestId = ImpressionsRecorder.generateRequestId()

                sduiBrowsePageComposer.getSDUIPage(
                    request = request,
                    requestId = requestId,
                    layoutElementOrSduiComponents = layoutElements.map { LayoutElementOrSduiComponent(layoutElement = it) },
                )
            }
        }
    }

    /**
     * Helper method to get category page ViewLayout on mobile
     */
    private fun getCategoryPageViewLayoutMobile(
        pathIdentifier: String,
        layoutElements: List<LayoutElement> = listOf(),
    ): ViewLayout {
        return actionScopedRequestInformationProvider.asMobileClient {
            retailerUserTester.inSession {
                val request = CategoryPageLayoutRequest(
                    pathIdentifier = pathIdentifier,
                    filterKeys = listOf(),
                )
                val requestId = ImpressionsRecorder.generateRequestId()

                sduiBrowsePageComposer.getSDUIPage(
                    request = request,
                    requestId = requestId,
                    layoutElementOrSduiComponents = layoutElements.map { LayoutElementOrSduiComponent(layoutElement = it) },
                )
            }
        }
    }

    /**
     * Helper to get the title component from a ViewLayout
     */
    private fun ViewLayout.getTitleComponent(): Component? = this.content
        .flatMap { section -> section.directComponents() }
        .firstOrNull { it.loggingData?.componentType == "TITLE_COMPONENT" }

    @Test
    fun `product-based c1 category does have title`() {
        // Women is a product-based c1 category
        val viewLayout = getCategoryPageViewLayout("women")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("Women")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `product-based c1 category does not have title on mobile`() {
        // Women is a product-based c1 category - should not show title on mobile
        val viewLayout = getCategoryPageViewLayoutMobile("women")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNull()
    }

    @Test
    fun `product-based c3 category has title`() {
        // women|apparel|outerwear is a product-based c3 category
        val viewLayout = getCategoryPageViewLayout("women|apparel|outerwear")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("Outerwear")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `brand-based c1 category with no layout elements has title`() {
        // all_brands is a brand-based c1 category
        val viewLayout = getCategoryPageViewLayout("all_brands")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("All Brands")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `all brands with organic filter shows Organic as title`() {
        // all_brands with maker_value:organic filter should show "Organic" as title
        val viewLayout = getCategoryPageViewLayout(
            pathIdentifier = "all_brands",
            filterKeys = listOf("maker_value:organic"),
        )

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("Organic")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `brand-based category with title banner element does not have title`() {
        // A title-banner element (e.g. MULTI_IMAGE_TITLE_BANNER) still suppresses the page title.
        val layoutElement = LayoutElement(
            identifier = retailerUserTester.token.id,
            retailerIdentifier = retailerUserTester.token.id,
            mainText = "Banner",
            type = LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER,
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            categoryPageIdentifier = "new_brands",
            secondaryIdentifier = "new_brands",
            onClickEventName = "new_brands_banner",
            recommenderClassName = "NewBrandsRecommender",
        )

        val viewLayout = getCategoryPageViewLayout("new_brands", listOf(layoutElement))

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNull()
    }

    @Test
    fun `product-based c3 category with new products has title and subtitle`() {
        // women|apparel|new_products ends with |new_products, so title uses the parent category name
        val viewLayout = getCategoryPageViewLayout("women|apparel|new_products")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("New in Apparel")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
        assertThat(titleComponent.headerComponent?.subTitle?.text).isEqualTo("Shop our fresh new finds in Apparel")
        assertThat(titleComponent.headerComponent!!.subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
    }

    @Test
    fun `new products hub subcategory shows New in title and subtitle`() {
        // new_products|jewelry is a subcategory under the New Products hub
        val viewLayout = getCategoryPageViewLayout("new_products|jewelry")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("New in Jewelry")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
        assertThat(titleComponent.headerComponent?.subTitle?.text).isEqualTo("Shop our fresh new finds in Jewelry")
        assertThat(titleComponent.headerComponent!!.subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
    }

    @Test
    fun `category bestsellers subcategory shows Bestsellers in parent category title`() {
        val viewLayout = getCategoryPageViewLayout("women|apparel|bestsellers")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNotNull()
        assertThat(titleComponent!!.headerComponent?.title?.text).isEqualTo("Bestsellers in Apparel")
        assertThat(titleComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `web category page does not set filter bar mode when XP enabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, true)

        val viewLayout = getCategoryPageViewLayout("women")

        assertThat(viewLayout.getFilterBarMode()).isNull()
    }

    @Test
    fun `mobile category page has SCROLL_AWAY filter bar mode when XP enabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, true)

        val viewLayout = getCategoryPageViewLayoutMobile("women")

        assertThat(viewLayout.getFilterBarMode()).isEqualTo(FilterBarMode.SCROLL_AWAY)
    }

    @Test
    fun `mobile category page does not set filter bar mode when XP disabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, false)

        val viewLayout = getCategoryPageViewLayoutMobile("women")

        assertThat(viewLayout.getFilterBarMode()).isNull()
    }

    @Test
    fun `hub pages do not have title`() {
        // fathers_day is a hub page that should not have a title section
        val viewLayout = getCategoryPageViewLayout("fathers_day")

        val titleComponent = viewLayout.getTitleComponent()
        assertThat(titleComponent).isNull()
    }
}
