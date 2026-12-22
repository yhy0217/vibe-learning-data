package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.navigation.FeaturedNavCardResolver
import com.faire.navigation.cards.CuratedNavigationSectionIds.BRAND_VALUES
import com.faire.navigation.cards.CuratedNavigationSectionIds.FEATURED_BRANDS
import com.faire.navigation.cards.CuratedNavigationSectionIds.HOLIDAY_SEASONAL
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabFeaturedCategoryTreatmentGridTest {
    private val settings = mockk<Settings>()
    private val featuredNavCardResolver = mockk<FeaturedNavCardResolver>()
    private val navigationTree = mockk<CategoryTree>()

    private lateinit var recommender: BrowseTabFeaturedCategoryComponentsProducerRecommender

    @BeforeEach
    fun setUp() {
        every { settings.get(any<RetailerSessionData>(), MOBILE_BROWSE_TAB_REMOVAL_261008) } returns true
        every { featuredNavCardResolver.getPromotionHubImage(any()) } returns null

        recommender = BrowseTabFeaturedCategoryComponentsProducerRecommender(
            featuredNavCardResolver = featuredNavCardResolver,
            browseTabTileGridUtils = BrowseTabTileGridUtilsTestFactory.create(
                visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>(),
            ),
            browseTabRemovalTreatmentResolver = BrowseTabRemovalTreatmentResolver(settings),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = [HOLIDAY_SEASONAL, BRAND_VALUES, FEATURED_BRANDS])
    fun `convert renders each featured section as a 3 column category tile grid in the treatment`(
        sectionIdentifier: String,
    ) {
        val result = recommender.convert(mobileAppContext(), updatedFor(group(sectionIdentifier)), TileBatch.EMPTY)

        val component = result.single()
        val grid = component.gridComponent!!
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(3)
        assertThat(grid.gridTitle?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Title $sectionIdentifier")
        assertThat(grid.gridCtaButton).isNull()
        assertThat(component.style!!.bottomSpacing).isEqualTo(Spacing.XL)
        assertThat(grid.tiles.map { it.squareImageTile?.label }).containsExactly("First", "Second")
        assertThat(grid.tiles.map { it.visualNavTile }).containsOnlyNulls()
        assertThat(grid.tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1)
        assertThat(grid.tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactly("$sectionIdentifier|first", "$sectionIdentifier|second")
        assertThat(grid.tiles.first().onClick.map { it.navigate })
            .containsExactly(NavigateAction(link = "/link/$sectionIdentifier/first"))
        assertThat(grid.tiles.first().squareImageTile?.image?.url).isEqualTo("https://cdn.faire.com/first.jpg")
    }

    @ParameterizedTest
    @ValueSource(strings = [HOLIDAY_SEASONAL, BRAND_VALUES, FEATURED_BRANDS])
    fun `convert keeps each featured section as the 2 column grid in control`(sectionIdentifier: String) {
        every { settings.get(any<RetailerSessionData>(), MOBILE_BROWSE_TAB_REMOVAL_261008) } returns false

        val result = recommender.convert(mobileAppContext(), updatedFor(group(sectionIdentifier)), TileBatch.EMPTY)

        val component = result.single()
        val grid = component.gridComponent!!
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(2)
        assertThat(component.style!!.bottomSpacing).isEqualTo(Spacing.L)
        assertThat(grid.tiles.map { it.visualNavTile?.title }).containsExactly("First", "Second")
        assertThat(grid.tiles.map { it.imageTile }).containsOnlyNulls()
    }

    @Test
    fun `convert keeps the 2 column grid when the request is not from the mobile app`() {
        val context = mobileAppContext()
        every { context.requestInformation.isMobileApp } returns false

        val result = recommender.convert(context, updatedFor(group(HOLIDAY_SEASONAL)), TileBatch.EMPTY)

        val grid = result.single().gridComponent!!
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(2)
        assertThat(grid.tiles.map { it.visualNavTile?.title }).containsExactly("First", "Second")
    }

    @Test
    fun `convert keeps per-tile onView assign setting actions in the treatment`() {
        val group = group(HOLIDAY_SEASONAL, identifiersForAssignment = listOf("SETTING_A", "SETTING_B"))

        val result = recommender.convert(mobileAppContext(), updatedFor(group), TileBatch.EMPTY)

        val tile = result.single().gridComponent!!.tiles.first()
        assertThat(tile.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly("SETTING_A", "SETTING_B")
    }

    @Test
    fun `convert renders SquareImageTiles in the treatment`() {
        val result = recommender.convert(mobileAppContext(), updatedFor(group(HOLIDAY_SEASONAL)), TileBatch.EMPTY)

        val tile = result.single().gridComponent!!.tiles.first()
        assertThat(tile.squareImageTile?.label).isEqualTo("First")
        assertThat(tile.squareImageTile?.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.SQUARE)
        assertThat(tile.squareImageTile?.image?.url).isEqualTo("https://cdn.faire.com/first.jpg")
    }

    private fun group(sectionIdentifier: String, identifiersForAssignment: List<String> = listOf()): FeaturedNavGroupData =
        FeaturedNavGroupData(
            sectionIdentifier = sectionIdentifier,
            displayName = "Title $sectionIdentifier",
            items = listOf("first", "second").map { name ->
                FeaturedNavItemData(
                    identifier = "$sectionIdentifier|$name",
                    displayText = name.replaceFirstChar { it.titlecase() },
                    url = "/link/$sectionIdentifier/$name",
                    nestedNavigationCardIdentifier = null,
                    categoryPathIdentifier = null,
                    hardcodedImageUrl = "https://cdn.faire.com/$name.jpg",
                    identifiersForAssignment = identifiersForAssignment,
                )
            },
        )

    private fun mobileAppContext(): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.navigationTree } returns navigationTree
        every { context.requestInformation.isMobileApp } returns true
        every { context.sessionData } returns mockk<RetailerSessionData>(relaxed = true)
        every { context.requestId } returns "req_test"
        every { context.layoutCompiler } returns null
        return context
    }

    private fun updatedFor(vararg featuredGroups: FeaturedNavGroupData): BrowseTabFeaturedCategoryComponentsUpdatedData =
        BrowseTabFeaturedCategoryComponentsUpdatedData(
            identifier = null,
            recommenderClassName = "BrowseTabFeaturedCategoryComponentsProducerRecommender",
            onClickEventName = BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION,
            type = ComponentType.CATEGORY_TILE_GRID,
            featuredGroups = featuredGroups.toList(),
        )
}
