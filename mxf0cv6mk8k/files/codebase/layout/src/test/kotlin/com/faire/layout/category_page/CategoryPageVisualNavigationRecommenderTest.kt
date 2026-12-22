package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT_C2_PATHS
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.GiftsHubSetting.GIFTS_HUB_PRODUCT_SEARCH_RPC_261118
import com.faire.layout.OnClickEventNames
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageVisualNavigationRecommender
import com.faire.layout.category_page.utils.CategoryPageVisualNavigationUtils
import com.faire.layout.category_page.utils.VisualNavigationUpdateXpUtils
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentConversionHelper
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutRetailer
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.PromotionalEventPhase
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class CategoryPageVisualNavigationRecommenderTest {
    private lateinit var sduiCarouselComponentConversionHelper: SDUICarouselComponentConversionHelper
    private lateinit var categoryPageVisualNavigationUtils: CategoryPageVisualNavigationUtils
    private lateinit var visualNavigationUpdateXpUtils: VisualNavigationUpdateXpUtils
    private lateinit var promotionalEventsService: PromotionalEventsService
    private lateinit var recommender: CategoryPageVisualNavigationRecommender

    private val navigationTree = mockk<CategoryTree>()
    private val retailer = LayoutRetailer(token = "ret_test", name = "Test Retailer", countryCode = "USA")

    @BeforeEach
    fun setUp() {
        sduiCarouselComponentConversionHelper = mockk(relaxed = true)
        categoryPageVisualNavigationUtils = mockk(relaxed = true)
        visualNavigationUpdateXpUtils = mockk(relaxed = true)
        promotionalEventsService = mockk(relaxed = true)
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns null

        recommender = CategoryPageVisualNavigationRecommender(
            sduiCarouselComponentConversionHelper = sduiCarouselComponentConversionHelper,
            categoryPageVisualNavigationUtils = categoryPageVisualNavigationUtils,
            visualNavigationUpdateXpUtils = visualNavigationUpdateXpUtils,
            promotionalEventsService = promotionalEventsService,
        )
    }

    @Test
    fun `recommend emits one layout element per path id from utils`() {
        val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)
        every { categoryPageVisualNavigationUtils.getPathIdsWithVisualNavigationCarousel() } returns listOf(
            "home_living",
            "bestsellers",
        )

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements.map { it.categoryPageIdentifier }).containsExactly("home_living", "bestsellers")
        assertThat(elements).allSatisfy { element ->
            assertThat(element.displayPage).isEqualTo(LayoutElement.DisplayPage.CATEGORY_PAGE)
            assertThat(element.type).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL)
            assertThat(element.placement).isEqualTo(LayoutElement.Placement.BELOW_TITLE)
            assertThat(element.onClickEventName).isEqualTo(OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION)
        }
    }

    @Test
    fun `mobile returns mobile carousel type`() {
        val pathIdentifier = "home_living"
        val context = newContext(platform = LayoutElement.Platform.APP)
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf("home_living|bedding"))

        val updated = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))!!

        assertThat(updated.type).isEqualTo(LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL)
        assertThat(updated.tokens).containsExactly("home_living|bedding")
    }

    @Test
    fun `null retailer returns null`() {
        val context = newContext(retailer = null)
        stubCategoryAt("home_living", treeLevel = 1)

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("home_living"))

        assertThat(result).isNull()
    }

    @Test
    fun `gifts C1 assigns the gifts hub setting on client view`() {
        val result = updateGiftsElement("gifts", targets = listOf("gifts|gifts_for_her"))

        assertThat(result!!.type).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL)
        assertThat(result.layoutElementDataAssignSettingsOnClientView)
            .containsExactly(GIFTS_HUB_PRODUCT_SEARCH_RPC_261118.name)
    }

    @ParameterizedTest
    @MethodSource("giftsC2Paths")
    fun `gifts C2 without visual nav targets emits a no op element that assigns the gifts hub setting`(
        pathIdentifier: String,
    ) {
        val result = updateGiftsElement(pathIdentifier, targets = listOf())

        assertThat(result!!.type).isEqualTo(LayoutElement.Type.NO_OP_LAYOUT_ELEMENT)
        assertThat(result.layoutElementDataAssignSettingsOnClientView)
            .containsExactly(GIFTS_HUB_PRODUCT_SEARCH_RPC_261118.name)
    }

    @Test
    fun `gifts C2 with visual nav targets keeps the carousel and assigns the gifts hub setting`() {
        val result = updateGiftsElement("gifts|gifts_for_her", targets = listOf("gifts|gifts_for_her|child"))

        assertThat(result!!.type).isEqualTo(LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL)
        assertThat(result.layoutElementDataAssignSettingsOnClientView)
            .containsExactly(GIFTS_HUB_PRODUCT_SEARCH_RPC_261118.name)
    }

    @Test
    fun `gifts page without a retailer emits nothing`() {
        val context = newContext(retailer = null)

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("gifts"))

        assertThat(result).isNull()
    }

    @Test
    fun `non gifts page does not assign the gifts hub setting`() {
        val pathIdentifier = "home_living"
        val context = newContext()
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf("home_living|bedding"))

        val result = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))

        assertThat(result!!.layoutElementDataAssignSettingsOnClientView).isEmpty()
    }

    @Test
    fun `finalizeSDUIComponent passes revampedMobileVisualNavEnabled=true for MOBILE_VISUAL_NAV_CAROUSEL`() {
        val conversionInput = LayoutElementConversionInput(
            layoutElement = LayoutElement(type = LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL),
        )
        val baseComponent = Component(carouselComponent = CarouselComponent())
        val expectedStyle = mockk<Component.ComponentStyle>()
        every {
            sduiCarouselComponentConversionHelper.getFinalizedVisualNavCarouselComponentStyle(
                component = baseComponent,
                revampedMobileVisualNavEnabled = true,
            )
        } returns expectedStyle

        val result = recommender.finalizeSDUIComponent(conversionInput, baseComponent)

        assertThat(result.style).isEqualTo(expectedStyle)
    }

    @Test
    fun `finalizeSDUIComponent passes revampedMobileVisualNavEnabled=false for non-mobile carousel type`() {
        val conversionInput = LayoutElementConversionInput(
            layoutElement = LayoutElement(type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL),
        )
        val baseComponent = Component(carouselComponent = CarouselComponent())
        val expectedStyle = mockk<Component.ComponentStyle>()
        every {
            sduiCarouselComponentConversionHelper.getFinalizedVisualNavCarouselComponentStyle(
                component = baseComponent,
                revampedMobileVisualNavEnabled = false,
            )
        } returns expectedStyle

        val result = recommender.finalizeSDUIComponent(conversionInput, baseComponent)

        assertThat(result.style).isEqualTo(expectedStyle)
    }

    @Test
    fun `empty target categories return null`() {
        val pathIdentifier = "home_living"
        val context = newContext()
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf())

        val result = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))

        assertThat(result).isNull()
    }

    @Test
    fun `all_brands page returns null during retailer pre-show`() {
        stubCurrentPhase(PromotionalEventPhase.RETAILER_PRE_SHOW)
        val context = newContext()

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("all_brands"))

        assertThat(result).isNull()
    }

    @Test
    fun `all_brands page returns null during insider day`() {
        stubCurrentPhase(PromotionalEventPhase.INSIDER_DAY)
        val context = newContext()

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("all_brands"))

        assertThat(result).isNull()
    }

    @Test
    fun `all_brands page returns null during standard showtime`() {
        stubCurrentPhase(PromotionalEventPhase.STANDARD_SHOWTIME)
        val context = newContext()

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("all_brands"))

        assertThat(result).isNull()
    }

    @Test
    fun `all_brands descendant page returns null during standard showtime`() {
        stubCurrentPhase(PromotionalEventPhase.STANDARD_SHOWTIME)
        val context = newContext()

        val result = recommender.updateOrRemoveElement(context, layoutElementFor("all_brands|jewelry"))

        assertThat(result).isNull()
    }

    @Test
    fun `all_brands page renders normally with no featured event`() {
        val pathIdentifier = "all_brands"
        val context = newContext()
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf("all_brands|jewelry"))

        val result = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))

        assertThat(result).isNotNull()
    }

    @Test
    fun `all_brands page still renders on mobile app during standard showtime`() {
        stubCurrentPhase(PromotionalEventPhase.STANDARD_SHOWTIME)
        val pathIdentifier = "all_brands"
        val context = newContext(platform = LayoutElement.Platform.APP)
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf("all_brands|jewelry"))

        val result = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))

        assertThat(result).isNotNull()
        assertThat(result!!.type).isEqualTo(LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL)
    }

    @Test
    fun `non all_brands page still renders during standard showtime`() {
        stubCurrentPhase(PromotionalEventPhase.STANDARD_SHOWTIME)
        val pathIdentifier = "home_living"
        val context = newContext()
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, listOf("home_living|bedding"))

        val result = recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))

        assertThat(result).isNotNull()
    }

    private fun updateGiftsElement(pathIdentifier: String, targets: List<String>): LayoutElement? {
        val context = newContext()
        stubCategoryAt(pathIdentifier, treeLevel = 1)
        stubVisualNavTargets(pathIdentifier, targets)
        return recommender.updateOrRemoveElement(context, layoutElementFor(pathIdentifier))
    }

    private fun stubCurrentPhase(phase: PromotionalEventPhase) {
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns FeaturedPromotionalEvent(
            currentPhase = phase,
        )
    }

    private fun newContext(
        platform: LayoutElement.Platform? = null,
        retailer: LayoutRetailer? = this.retailer,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.platform } returns platform
        every { context.navigationTree } returns navigationTree
        every { context.retailer } returns retailer
        return context
    }

    private fun stubCategoryAt(pathIdentifier: String, treeLevel: Int) {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier, any()) } returns Category(
            pathIdentifier = pathIdentifier,
            name = pathIdentifier.split("|").last(),
            urlId = pathIdentifier.replace("|", "-"),
            treeLevel = treeLevel,
            isProductBased = true,
            type = Category.Type.PRODUCT,
        )
    }

    private fun stubVisualNavTargets(pathIdentifier: String, targets: List<String>) {
        every {
            categoryPageVisualNavigationUtils.getVisualNavigationTargetPathIds(
                retailerToken = any(),
                pathIdentifier = pathIdentifier,
                navigationTree = any(),
                retailer = any(),
            )
        } returns targets
    }

    private fun layoutElementFor(pathIdentifier: String): LayoutElement = LayoutElement(
        displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
        categoryPageIdentifier = pathIdentifier,
        type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
        placement = LayoutElement.Placement.BELOW_TITLE,
        onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
    )

    companion object {
        @JvmStatic
        fun giftsC2Paths(): List<String> = EVERGREEN_GIFT_C2_PATHS.toList()
    }
}
