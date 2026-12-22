package com.faire.layout.category_page

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseFullWidthTitleBannerImageRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.InsiderShoppingPageUpsellBannerRecommender
import com.faire.layout.category_page.utils.BrowsePageTitleProvider
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageTitleComponentProducerRecommenderTest {
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>
    private lateinit var browsePageTitleProvider: BrowsePageTitleProvider
    private lateinit var headerCommunityComponentResolver: HeaderCommunityComponentResolver
    private lateinit var recommender: CategoryPageTitleComponentProducerRecommender

    private val sessionData = mockk<SessionData>(relaxed = true)
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>(relaxed = true)
    private val requestInformation = mockk<RequestInformation>()
    private val settings = mockk<Settings>(relaxed = true)

    @BeforeEach
    fun setUp() {
        actionScopedRequestInformation = mockk(relaxed = true)
        browsePageTitleProvider = mockk(relaxed = true)
        headerCommunityComponentResolver = mockk()

        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns false

        recommender = CategoryPageTitleComponentProducerRecommender(
            actionScopedRequestInformation = actionScopedRequestInformation,
            browsePageTitleProvider = browsePageTitleProvider,
            headerCommunityComponentResolver = headerCommunityComponentResolver,
            settings = settings,
        )
    }

    @Test
    fun `produces returns null on the mobile app`() {
        every { requestInformation.isMobileApp } returns true
        val context = newContext(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null for FPS placement`() {
        val context = newContext(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.FPS))

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns data for web TOP placement`() {
        val context = newContext(CategoryPageLayoutRequest(viewLayoutPlacement = ViewLayoutPlacement.TOP))

        assertThat(recommender.produces(context)).isNotNull()
    }

    @Test
    fun `convert builds a title component from the resolved title section`() {
        val request = CategoryPageLayoutRequest(pathIdentifier = "home_living", filterKeys = listOf("key"))
        val context = newContext(request)
        every {
            browsePageTitleProvider.getPageTitleSection(
                pathIdentifier = "home_living",
                filterKeys = listOf("key"),
                layoutElementOrSduiComponents = listOf(),
                navigationTree = navigationTree,
                retailerToken = "ret_test".toToken(),
            )
        } returns BrowsePageTitleProvider.TitleSection(title = "Home & Living", subtitle = "Best sellers")

        val components = recommender.convert(context, CategoryPageTitleComponentData(), mockk<TileBatch>(relaxed = true))

        val component = components.single()
        assertThat(component.loggingData?.componentType).isEqualTo("TITLE_COMPONENT")
        assertThat(component.headerComponent?.title?.text).isEqualTo("Home & Living")
        assertThat(component.headerComponent?.subTitle?.text).isEqualTo("Best sellers")
        assertThat(component.headerCommunityComponent).isNull()
    }

    @Test
    fun `convert builds a community title component when header community component is enabled`() {
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns true
        val request = CategoryPageLayoutRequest(pathIdentifier = "home_living", filterKeys = listOf("key"))
        val context = newContext(request)
        every {
            browsePageTitleProvider.getPageTitleSection(
                pathIdentifier = "home_living",
                filterKeys = listOf("key"),
                layoutElementOrSduiComponents = listOf(),
                navigationTree = navigationTree,
                retailerToken = "ret_test".toToken(),
            )
        } returns BrowsePageTitleProvider.TitleSection(title = "Home & Living", subtitle = "Best sellers")

        val components = recommender.convert(context, CategoryPageTitleComponentData(), mockk<TileBatch>(relaxed = true))

        val component = components.single()
        assertThat(component.loggingData?.componentType).isEqualTo("TITLE_COMPONENT")
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!.title!!.slateTextSegments.single()) {
            assertThat(content).isEqualTo("Home & Living")
            assertThat(type).isEqualTo(TextStyleType.PAGE_HEADER)
        }
        assertThat(component.headerCommunityComponent!!.text!!.subtitle).isEqualTo("Best sellers")
    }

    @Test
    fun `convert hides the subtitle on new products pages for treatment retailers`() {
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val component = convertWithSubtitle(pathIdentifier = "paper_novelty|new_products")

        assertThat(component.headerComponent?.title?.text).isEqualTo("New in Paper & novelty")
        assertThat(component.headerComponent?.subTitle).isNull()
    }

    @Test
    fun `convert hides the community subtitle on new products pages for treatment retailers`() {
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns true
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val component = convertWithSubtitle(pathIdentifier = "new_products|paper_novelty")

        assertThat(component.headerCommunityComponent!!.text!!.subtitle).isNull()
    }

    @Test
    fun `convert keeps the subtitle on new products pages for control retailers`() {
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns false

        val component = convertWithSubtitle(pathIdentifier = "paper_novelty|new_products")

        assertThat(component.headerComponent?.subTitle?.text).isEqualTo("Shop our fresh new finds")
    }

    @Test
    fun `convert keeps the subtitle on non new products pages for treatment retailers`() {
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val component = convertWithSubtitle(pathIdentifier = "bestsellers|paper_novelty")

        assertThat(component.headerComponent?.subTitle?.text).isEqualTo("Shop our fresh new finds")
    }

    @Test
    fun `convert returns empty list when the title section resolves to null`() {
        val request = CategoryPageLayoutRequest(pathIdentifier = "home_living")
        val context = newContext(request)
        every {
            browsePageTitleProvider.getPageTitleSection(any(), any(), any(), any(), any())
        } returns null

        val components = recommender.convert(context, CategoryPageTitleComponentData(), mockk<TileBatch>(relaxed = true))

        assertThat(components).isEmpty()
    }

    @Test
    fun `finalAdjustment keeps the title when no sibling title banner is present`() {
        val context = newContext(CategoryPageLayoutRequest())
        val ownData = CategoryPageTitleComponentData()
        val siblingData = mockk<RecommenderData>(relaxed = true)

        val result = recommender.finalAdjustment(context, ownData, listOf(siblingData))

        assertThat(result).isEqualTo(ownData)
    }

    @Test
    fun `finalAdjustment suppresses the title when a sibling title banner is present`() {
        val context = newContext(CategoryPageLayoutRequest())
        val ownData = CategoryPageTitleComponentData()
        val siblingData = mockk<RecommenderData>(relaxed = true)
        every { siblingData.recommenderClassName } returns BrowseFullWidthTitleBannerImageRecommender::class.simpleName
        every { siblingData.type } returns ComponentType.MULTI_IMAGE_TITLE_BANNER

        val result = recommender.finalAdjustment(context, ownData, listOf(siblingData))

        assertThat(result).isNull()
    }

    @Test
    fun `finalAdjustment suppresses the title when a sibling SDUI-native banner has no component type`() {
        val context = newContext(CategoryPageLayoutRequest())
        val ownData = CategoryPageTitleComponentData()
        val siblingData = mockk<RecommenderData>(relaxed = true)
        every { siblingData.recommenderClassName } returns
            CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender::class.simpleName
        every { siblingData.type } returns null

        val result = recommender.finalAdjustment(context, ownData, listOf(siblingData))

        assertThat(result).isNull()
    }

    @Test
    fun `finalAdjustment suppresses the title when a sibling insider upsell banner is present`() {
        val context = newContext(CategoryPageLayoutRequest())
        val ownData = CategoryPageTitleComponentData()
        val siblingData = mockk<RecommenderData>(relaxed = true)
        every { siblingData.recommenderClassName } returns InsiderShoppingPageUpsellBannerRecommender::class.simpleName
        every { siblingData.type } returns null

        val result = recommender.finalAdjustment(context, ownData, listOf(siblingData))

        assertThat(result).isNull()
    }

    @Test
    fun `finalAdjustment keeps the title when a sibling banner was no-op'd`() {
        val context = newContext(CategoryPageLayoutRequest())
        val ownData = CategoryPageTitleComponentData()
        val siblingData = mockk<RecommenderData>(relaxed = true)
        every { siblingData.recommenderClassName } returns BrowseFullWidthTitleBannerImageRecommender::class.simpleName
        every { siblingData.type } returns ComponentType.NO_OP_LAYOUT_ELEMENT

        val result = recommender.finalAdjustment(context, ownData, listOf(siblingData))

        assertThat(result).isEqualTo(ownData)
    }

    private fun convertWithSubtitle(pathIdentifier: String): Component {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier) } returns Category(pathIdentifier = pathIdentifier)
        every {
            browsePageTitleProvider.getPageTitleSection(pathIdentifier, any(), any(), any(), any())
        } returns BrowsePageTitleProvider.TitleSection(
            title = "New in Paper & novelty",
            subtitle = "Shop our fresh new finds",
        )
        val context = newContext(CategoryPageLayoutRequest(pathIdentifier = pathIdentifier), retailerSessionData)

        return recommender.convert(context, CategoryPageTitleComponentData(), mockk<TileBatch>(relaxed = true)).single()
    }

    private fun newContext(
        request: CategoryPageLayoutRequest,
        sessionData: SessionData = this.sessionData,
    ): TestLayoutCompilerContext {
        val context = TestLayoutCompilerContext(
            retailerTokenOptional = "ret_test".toToken<RETAILER>(),
            categoryTree = navigationTree,
            sessionData = sessionData,
        )
        context.setRequest(request)
        return context
    }

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>,
        override val categoryTree: CategoryTree,
        override val sessionData: SessionData,
    ) : UnimplementedLayoutCompilerContext() {
        override val navigationTree: CategoryTree = categoryTree
    }
}
