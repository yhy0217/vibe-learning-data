package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.category.CategoryTree
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_page_composers.ScrollAwayFilterBarModeResolver
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.BannerComponent
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PAGE_DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageLayoutCompilerComponentStyleTest {
    private val navigationTree = mockk<CategoryTree> {
        every { findCategoryByPathIdentifier(any(), any()) } returns Category(isProductBased = true)
    }
    private val layoutCompilerContext = object : UnimplementedLayoutCompilerContext() {
        override val navigationTree: CategoryTree = this@CategoryPageLayoutCompilerComponentStyleTest.navigationTree
    }
    private val layoutCompilerContextProvider = mockk<ActionScoped<LayoutCompilerContext>> {
        every { get() } returns layoutCompilerContext
    }
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns false
    }
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns retailerSessionData
    }
    private val settings = mockk<Settings>(relaxed = true) {
        every { get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns false
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }

    private val categoryPageGridHelper = mockk<CategoryPageGridHelper>(relaxed = true) {
        every { getTopSectionContentWidth(any()) } answers { callOriginal() }
        every { getFpsSectionContentWidth(any(), any()) } answers { callOriginal() }
        every { getFpsSectionTopPadding(any(), any()) } answers { callOriginal() }
        every { getFilterBarLoggingData(any()) } answers { callOriginal() }
    }

    private val scrollAwayFilterBarModeResolver = mockk<ScrollAwayFilterBarModeResolver> {
        every { resolveForCategoryPage(any(), any()) } returns null
    }

    private val compiler = CategoryPageLayoutCompiler(
        browseConfigFetcher = mockk(relaxed = true),
        sessionDataProvider = sessionDataProvider,
        categoryValidator = mockk(relaxed = true),
        settings = settings,
        actionScopedRequestInformation = actionScopedRequestInformation,
        categoryPageGridHelper = categoryPageGridHelper,
        navigationTreeService = mockk(relaxed = true),
        pageTemplateSelector = mockk(relaxed = true),
        layoutCompilerContextProvider = layoutCompilerContextProvider,
        scrollAwayFilterBarModeResolver = scrollAwayFilterBarModeResolver,
    )

    @Test
    fun `the brands carousel sits flush against the product grid on a seasonal hub on web`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)

        val style = styleFor(brandsCarousel())

        assertThat(style.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        assertThat(style.responsiveBottomSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
    }

    @Test
    fun `the brands carousel keeps its app spacing on a seasonal hub in the apps`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP, isWeb = false)

        val style = styleFor(brandsCarousel())

        assertThat(style.responsiveTopSpacing).isEqualTo(
            PAGE_DEFAULT_SPACING.copy(
                mobileAndAbove = Spacing.SPACING_NONE,
                desktopAndAbove = Spacing.SPACING_NONE,
            ),
        )
        assertThat(style.responsiveBottomSpacing)
            .isEqualTo(PAGE_DEFAULT_SPACING.copy(mobileAndAbove = Spacing.SPACING_NONE))
    }

    @Test
    fun `the brands carousel keeps the page default spacing off a seasonal hub`() {
        setupCategoryPage(pathIdentifier = "women")

        val style = styleFor(brandsCarousel())

        assertThat(style.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        assertThat(style.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `other carousels keep the page default spacing on a seasonal hub`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)

        val style = styleFor(carousel(componentName = "browse_recently_viewed_recommender_fall_shop_web"))

        assertThat(style.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `only the hero banner's viewport copies drop their top spacing on a seasonal hub`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)

        val styles = compiler.componentStyleAdjustments(
            listOf(imageBanner(), imageBanner(), brandsCarousel(), imageBanner()),
        )

        listOf(0, 1).forEach { index ->
            assertThat(styles.getValue(index)!!.topSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(styles.getValue(index)!!.responsiveTopSpacing).isNull()
        }
        assertThat(styles.getValue(3)!!.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `only the first hero banner copy drops its top spacing off a seasonal hub`() {
        setupCategoryPage(pathIdentifier = "women")

        val styles = compiler.componentStyleAdjustments(listOf(imageBanner(), imageBanner()))

        assertThat(styles.getValue(0)!!.topSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(styles.getValue(1)!!.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `the visual nav drops its bottom spacing for treatment retailers`() {
        setupCategoryPage(pathIdentifier = "women")
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val style = styleFor(visualNav())

        assertThat(style.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        assertThat(style.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(style.responsiveBottomSpacing).isNull()
    }

    @Test
    fun `the visual nav keeps the page default spacing for control retailers`() {
        setupCategoryPage(pathIdentifier = "women")
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns false

        val style = styleFor(visualNav())

        assertThat(style.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        assertThat(style.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `the hero banner's viewport copies drop their bottom spacing on a seasonal hub for treatment retailers`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val styles = compiler.componentStyleAdjustments(listOf(heroBanner(), heroBanner()))

        listOf(0, 1).forEach { index ->
            assertThat(styles.getValue(index)!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(styles.getValue(index)!!.responsiveBottomSpacing).isNull()
            assertThat(styles.getValue(index)!!.responsiveTopSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        }
    }

    @Test
    fun `the hero banner's viewport copies keep their bottom spacing on a seasonal hub for control retailers`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns false

        val styles = compiler.componentStyleAdjustments(listOf(heroBanner(), heroBanner()))

        listOf(0, 1).forEach { index ->
            assertThat(styles.getValue(index)!!.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        }
    }

    @Test
    fun `a hero banner above another component keeps its bottom spacing on a seasonal hub for treatment retailers`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val styles = compiler.componentStyleAdjustments(
            listOf(heroBanner(), carousel(componentName = "browse_recently_viewed_recommender_fall_shop_web")),
        )

        assertThat(styles.getValue(0)!!.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `a trailing non-hero banner keeps its bottom spacing on a seasonal hub for treatment retailers`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val styles = compiler.componentStyleAdjustments(listOf(heroBanner(), imageBanner()))

        listOf(0, 1).forEach { index ->
            assertThat(styles.getValue(index)!!.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        }
    }

    @Test
    fun `the hero banner keeps its bottom spacing on a seasonal hub in the apps for treatment retailers`() {
        setupCategoryPage(pathIdentifier = FALL_SHOP, isWeb = false)
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val styles = compiler.componentStyleAdjustments(listOf(heroBanner(), heroBanner()))

        listOf(0, 1).forEach { index ->
            assertThat(styles.getValue(index)!!.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
        }
    }

    @Test
    fun `a trailing banner keeps its bottom spacing off a seasonal hub for treatment retailers`() {
        setupCategoryPage(pathIdentifier = "women")
        every { settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120) } returns true

        val styles = compiler.componentStyleAdjustments(listOf(visualNav(), heroBanner()))

        assertThat(styles.getValue(1)!!.responsiveBottomSpacing).isEqualTo(PAGE_DEFAULT_SPACING)
    }

    @Test
    fun `a community header right above the product grid sits flush against it like a legacy header`() {
        setupCategoryPage(pathIdentifier = "women")

        val legacyHeaderStyle = styleFor(Component(headerComponent = HeaderComponent()))
        val communityHeaderStyle = styleFor(Component(headerCommunityComponent = HeaderCommunityComponent()))

        assertThat(communityHeaderStyle).isEqualTo(legacyHeaderStyle)
        assertThat(communityHeaderStyle.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(communityHeaderStyle.responsiveBottomSpacing).isNull()
    }

    private fun styleFor(component: Component): Component.ComponentStyle =
        compiler.componentStyleAdjustments(listOf(component)).getValue(0)!!

    private fun setupCategoryPage(pathIdentifier: String, isWeb: Boolean = true) {
        layoutCompilerContext.setSecondaryIdentifier(pathIdentifier)
        every { requestInformation.isWeb } returns isWeb
    }

    private fun visualNav(): Component = Component(
        carouselComponent = CarouselComponent(),
        loggingData = ComponentLoggingData(componentType = "TWO_ROW_IMAGE_FAN_TILE_CAROUSEL"),
    )

    private fun brandsCarousel(): Component =
        carousel(componentName = "browse_recommended_brands_recommender_fall_shop_web")

    private fun carousel(componentName: String): Component = Component(
        carouselComponent = CarouselComponent(),
        loggingData = ComponentLoggingData(componentName = componentName),
    )

    private fun heroBanner(): Component = Component(
        bannerComponent = BannerComponent(
            style = BannerComponent.BannerStyle(variant = BannerVariant.ANNOUNCEMENT_BANNER),
        ),
        loggingData = ComponentLoggingData(componentType = "MULTI_IMAGE_TITLE_BANNER"),
    )

    private fun imageBanner(): Component = Component(
        bannerComponent = BannerComponent(
            style = BannerComponent.BannerStyle(variant = BannerVariant.IMAGE_BANNER),
        ),
    )
}
