package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.OnClickEventNames.BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.navigation.FeaturedNavCardResolver
import com.faire.navigation.cards.CuratedNavigationSectionIds
import com.faire.navigation.cards.NavigationCardConstants
import com.faire.proto.data.Category
import com.faire.proto.data.ClientPlatformType
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.NavigationAccordionComponent
import com.faire.proto.data.NavigationCard
import com.faire.proto.data.NavigationCardComponent
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationImageLink
import com.faire.proto.data.NavigationTextLink
import com.faire.proto.data.NavigationTextWithImageLink
import com.faire.proto.data.NavigationVisibility.VISIBLE
import com.faire.proto.data.SlateTextElement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val EXPECTED_PLACEHOLDER_IMAGE_URL =
    "$FASTLY_CDN_BASE_URL/f17989bac0702d154c656ef1434ab4a48891df322cccb6b138036f81cba505e9.jpeg"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabFeaturedCategoryComponentsProducerRecommenderTest {
    private val featuredNavCardResolver = mockk<FeaturedNavCardResolver>()
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>()
    private val browseTabRemovalTreatmentResolver = mockk<BrowseTabRemovalTreatmentResolver>()
    private val navigationTree = mockk<CategoryTree>()
    private val retailerToken = "ret_featured".toToken<RETAILER>()

    private lateinit var recommender: BrowseTabFeaturedCategoryComponentsProducerRecommender

    @BeforeEach
    fun setUp() {
        recommender = BrowseTabFeaturedCategoryComponentsProducerRecommender(
            featuredNavCardResolver = featuredNavCardResolver,
            browseTabTileGridUtils = BrowseTabTileGridUtilsTestFactory.create(
                visualNavCategoryTileResolver = visualNavCategoryTileResolver,
            ),
            browseTabRemovalTreatmentResolver = browseTabRemovalTreatmentResolver,
        )
        every { browseTabRemovalTreatmentResolver.isInTreatment(any()) } returns false
        // Default: no promotion hub image is available. Tests that exercise the hub-image path
        // override this for the specific identifier they care about.
        every { featuredNavCardResolver.getPromotionHubImage(any()) } returns null
    }

    @Test
    fun `produces extracts supported accordion groups on android`() {
        val context = compilerContext()
        every {
            featuredNavCardResolver.getFeaturedNavCard(
                platformType = ClientPlatformType.APP_ANDROID,
                navigationTree = navigationTree,
                retailerToken = retailerToken,
            )
        } returns featuredNavCard(
            holidayItems = listOf(
                textComponent(
                    identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}",
                    displayText = CategoryNames.MOTHERS_DAY_SHOP,
                    categoryPathIdentifier = "featured|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}",
                ),
                textComponent(
                    identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.FALL_SHOP}",
                    displayText = CategoryNames.FALL_SHOP,
                    categoryPathIdentifier = "featured|${CategoryPathIdentifiers.FALL_SHOP}",
                ),
            ),
        )

        val result = recommender.produces(context) as BrowseTabFeaturedCategoryComponentsUpdatedData

        assertThat(result.onClickEventName).isEqualTo(BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION)
        assertThat(result.type).isEqualTo(ComponentType.CATEGORY_TILE_GRID)
        assertThat(result.featuredGroups.map { it.sectionIdentifier })
            .containsExactly(
                CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                CuratedNavigationSectionIds.BRAND_VALUES,
                CuratedNavigationSectionIds.FEATURED_BRANDS,
            )
        assertThat(result.featuredGroups.first().items.map { it.identifier })
            .containsExactly(
                "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}",
                "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.FALL_SHOP}",
            )
        assertThat(result.featuredGroups.flatMap { it.items }.map { it.identifier })
            .doesNotContain("featured_image")
    }

    @Test
    fun `produces routes ios requests to APP_IOS featured nav card`() {
        val context = compilerContext(platformType = ClientPlatformType.APP_IOS)
        every {
            featuredNavCardResolver.getFeaturedNavCard(
                platformType = ClientPlatformType.APP_IOS,
                navigationTree = navigationTree,
                retailerToken = retailerToken,
            )
        } returns featuredNavCard(
            holidayItems = listOf(
                textComponent(
                    identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}",
                    displayText = CategoryNames.MOTHERS_DAY_SHOP,
                    categoryPathIdentifier = "featured|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}",
                ),
            ),
        )

        val result = recommender.produces(context) as BrowseTabFeaturedCategoryComponentsUpdatedData

        assertThat(result.featuredGroups.first().items.map { it.identifier })
            .containsExactly("${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.MOTHERS_DAY_SHOP}")
    }

    @Test
    fun `produces returns null when retailer token is absent`() {
        val context = compilerContext(retailerTokenOverride = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `convert builds tiles for both category and non category items`() {
        val context = compilerContext()
        val fallHolidayPath = CategoryPathIdentifiers.FALL_SHOP
        val category = category(fallHolidayPath)
        every { navigationTree.findCategoryByPathIdentifier(fallHolidayPath) } returns category
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/featured-front.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(fallHolidayPath) } returns listOf(category)
        "https://www.faire.com/category/featured/fall_shop".toHttpUrl()

        val result = recommender.convert(
            context = context,
            data = updatedData(
                listOf(
                    FeaturedNavGroupData(
                        sectionIdentifier = CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                        displayName = "Holidays and seasonal",
                        items = listOf(
                            itemData(
                                identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.FALL_SHOP}",
                                displayText = CategoryNames.FALL_SHOP,
                                categoryPathIdentifier = fallHolidayPath,
                                url = "/category/Fall%20Shop",
                            ),
                            itemData(
                                identifier = "${CuratedNavigationSectionIds.BRAND_VALUES}_accordion|eco_friendly",
                                displayText = CategoryNames.ECO_FRIENDLY_PRODUCTS,
                                categoryPathIdentifier = null,
                                url = "/suppliers/All Brands/brand-value/eco-friendly",
                            ),
                        ),
                    ),
                ),
            ),
            batch = TileBatch.EMPTY,
        )

        val grid = result.single().gridComponent!!
        assertThat(grid.gridTitle?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Holidays and seasonal")
        assertThat(grid.tiles).hasSize(2)
        with(grid.tiles.first()) {
            assertThat(visualNavTile?.title).isEqualTo(CategoryNames.FALL_SHOP)
            assertThat(visualNavTile?.firstImageUrl).isEqualTo("https://cdn.faire.com/featured-front.jpg")
            assertThat(onClick.map { it.navigate }).containsExactly(NavigateAction(link = "/category/Fall%20Shop"))
        }
        with(grid.tiles.last()) {
            assertThat(visualNavTile?.title).isEqualTo(CategoryNames.ECO_FRIENDLY_PRODUCTS)
            assertThat(visualNavTile?.firstImageUrl).isEqualTo(EXPECTED_PLACEHOLDER_IMAGE_URL)
            assertThat(onClick.map { it.navigate })
                .containsExactly(NavigateAction(link = "/suppliers/All Brands/brand-value/eco-friendly"))
        }
    }

    @Test
    fun `convert wires identifiersForAssignment into per-tile onView assign setting actions`() {
        val context = compilerContext()
        val fallHolidayPath = "featured|${CategoryPathIdentifiers.FALL_SHOP}"
        val category = category(fallHolidayPath)
        every { navigationTree.findCategoryByPathIdentifier(fallHolidayPath) } returns category
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/featured-front.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(fallHolidayPath) } returns listOf(category)
        "https://www.faire.com/category/featured/fall_shop".toHttpUrl()

        val result = recommender.convert(
            context = context,
            data = updatedData(
                listOf(
                    FeaturedNavGroupData(
                        sectionIdentifier = CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                        displayName = "Holidays and seasonal",
                        items = listOf(
                            itemData(
                                identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.FALL_SHOP}",
                                displayText = CategoryNames.FALL_SHOP,
                                categoryPathIdentifier = fallHolidayPath,
                                identifiersForAssignment = listOf("SETTING_A", "SETTING_B"),
                            ),
                        ),
                    ),
                ),
            ),
            batch = TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly("SETTING_A", "SETTING_B")
    }

    @Test
    fun `convert prefers the promotion hub image for seasonal items over the category tile image`() {
        val context = compilerContext()
        val fallHolidayPath = "featured|${CategoryPathIdentifiers.FALL_SHOP}"
        val category = category(fallHolidayPath)
        every { navigationTree.findCategoryByPathIdentifier(fallHolidayPath) } returns category
        // Resolver has a category image — but the hub image should win.
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/should-not-be-used.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(fallHolidayPath) } returns listOf(category)
        "https://www.faire.com/category/featured/fall_shop".toHttpUrl()
        every { featuredNavCardResolver.getPromotionHubImage(fallHolidayPath) } returns
            Image(url = "https://cdn.faire.com/hub-fall-shop.jpg", altText = "navigation.fall_shop")

        val result = recommender.convert(
            context = context,
            data = updatedData(
                listOf(
                    FeaturedNavGroupData(
                        sectionIdentifier = CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                        displayName = "Holidays and seasonal",
                        items = listOf(
                            itemData(
                                identifier = "${CuratedNavigationSectionIds.HOLIDAY_SEASONAL}_accordion|${CategoryPathIdentifiers.FALL_SHOP}",
                                displayText = CategoryNames.FALL_SHOP,
                                categoryPathIdentifier = fallHolidayPath,
                            ),
                        ),
                    ),
                ),
            ),
            batch = TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo("https://cdn.faire.com/hub-fall-shop.jpg")
    }

    @Test
    fun `convert falls back to default image and url when category cannot be found`() {
        val context = compilerContext()
        val missingPath = "featured|missing"
        val missingItem = itemData(
            identifier = "holiday_seasonal_accordion|missing",
            displayText = "Missing category",
            categoryPathIdentifier = missingPath,
            url = "/category/$missingPath",
        )
        every { navigationTree.findCategoryByPathIdentifier(missingPath) } returns null
        every { navigationTree.findPathCategoriesByPathIdentifier(missingPath) } returns listOf()

        val result = recommender.convert(
            context = context,
            data = updatedData(
                listOf(
                    FeaturedNavGroupData(
                        sectionIdentifier = CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                        displayName = "Holidays and seasonal",
                        items = listOf(missingItem),
                    ),
                ),
            ),
            batch = TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.title).isEqualTo("Missing category")
        assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo(EXPECTED_PLACEHOLDER_IMAGE_URL)
        assertThat(tile.onClick.map { it.navigate }).containsExactly(NavigateAction(link = "/category/$missingPath"))
    }

    @Test
    fun `convert resolves Faire Source shop tile image from navigation tree square category tiles`() {
        val context = compilerContext()
        val faireSourcePath = CategoryPathIdentifiers.FAIRE_SOURCE
        val category = category(faireSourcePath)
        every { navigationTree.findCategoryByPathIdentifier(faireSourcePath) } returns category
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/faire-source-square.jpg")

        val result = recommender.convert(
            context = context,
            data = updatedData(
                listOf(
                    FeaturedNavGroupData(
                        sectionIdentifier = CuratedNavigationSectionIds.FEATURED_BRANDS,
                        displayName = "Featured brands",
                        items = listOf(
                            itemData(
                                identifier = "${CuratedNavigationSectionIds.FEATURED_BRANDS}_accordion|" +
                                    NavigationCardConstants.FAIRE_SOURCE_SHOP_PATH_IDENTIFIER,
                                displayText = CategoryNames.FAIRE_SOURCE,
                                categoryPathIdentifier = faireSourcePath,
                                url = "/source",
                            ),
                        ),
                    ),
                ),
            ),
            batch = TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo("https://cdn.faire.com/faire-source-square.jpg")
        assertThat(tile.onClick.map { it.navigate }).containsExactly(NavigateAction(link = "/source"))
    }

    @Test
    fun `textWithImageLink hardcoded image is surfaced on the rendered tile`() {
        val context = compilerContext()
        // No category-image/hub stubs: the hardcoded image must short-circuit category resolution.
        every {
            featuredNavCardResolver.getFeaturedNavCard(
                platformType = ClientPlatformType.APP_ANDROID,
                navigationTree = navigationTree,
                retailerToken = retailerToken,
            )
        } returns NavigationCard(
            uniqueIdentifier = "featured_mobile_app_card",
            components = listOf(
                accordionCardComponent(
                    sectionId = CuratedNavigationSectionIds.BRAND_VALUES,
                    title = "Brand values",
                    subComponents = listOf(
                        textWithImageComponent(
                            identifier = "${CuratedNavigationSectionIds.BRAND_VALUES}_accordion|eco_friendly",
                            displayText = CategoryNames.ECO_FRIENDLY_PRODUCTS,
                            imageUrl = "https://cdn.faire.com/fastly/eco-friendly.jpeg",
                            url = "/suppliers/All Brands/brand-value/eco-friendly",
                        ),
                    ),
                ),
            ),
        )

        val data = recommender.produces(context) as BrowseTabFeaturedCategoryComponentsUpdatedData
        val tile = recommender.convert(context, data, TileBatch.EMPTY).single().gridComponent!!.tiles.single()

        assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo("https://cdn.faire.com/fastly/eco-friendly.jpeg")
    }

    private fun compilerContext(
        retailerTokenOverride: Token<RETAILER>? = retailerToken,
        platformType: ClientPlatformType = ClientPlatformType.APP_ANDROID,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.isAndroidApp } returns (platformType == ClientPlatformType.APP_ANDROID)
        every { requestInformation.isIosApp } returns (platformType == ClientPlatformType.APP_IOS)
        every { context.navigationTree } returns navigationTree
        every { context.retailerTokenOptional } returns retailerTokenOverride
        every { context.requestId } returns "req_test"
        every { context.requestInformation } returns requestInformation
        every { context.layoutCompiler } returns null
        return context
    }

    private fun updatedData(
        featuredGroups: List<FeaturedNavGroupData>,
    ): BrowseTabFeaturedCategoryComponentsUpdatedData = BrowseTabFeaturedCategoryComponentsUpdatedData(
        identifier = null,
        recommenderClassName = "BrowseTabFeaturedCategoryComponentsProducerRecommender",
        onClickEventName = BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION,
        type = ComponentType.CATEGORY_TILE_GRID,
        featuredGroups = featuredGroups,
    )

    private fun featuredNavCard(holidayItems: List<NavigationComponent>): NavigationCard {
        return NavigationCard(
            uniqueIdentifier = "featured_mobile_app_card",
            components = listOf(
                NavigationCardComponent(
                    navigationComponent = NavigationComponent(
                        uniqueIdentifier = "featured_image",
                        visibility = VISIBLE,
                        imageLink = NavigationImageLink(),
                    ),
                ),
                accordionCardComponent(
                    sectionId = CuratedNavigationSectionIds.HOLIDAY_SEASONAL,
                    title = "Holidays and seasonal",
                    subComponents = holidayItems,
                ),
                accordionCardComponent(
                    sectionId = CuratedNavigationSectionIds.BRAND_VALUES,
                    title = "Brand values",
                    subComponents = listOf(
                        textComponent(
                            identifier = "${CuratedNavigationSectionIds.BRAND_VALUES}_accordion|eco_friendly",
                            displayText = CategoryNames.ECO_FRIENDLY_PRODUCTS,
                            categoryPathIdentifier = null,
                            url = "/suppliers/All Brands/brand-value/eco-friendly",
                        ),
                    ),
                ),
                accordionCardComponent(
                    sectionId = CuratedNavigationSectionIds.FEATURED_BRANDS,
                    title = "Featured brands",
                    subComponents = listOf(
                        textComponent(
                            identifier = "${CuratedNavigationSectionIds.FEATURED_BRANDS}_accordion|${CategoryPathIdentifiers.ALL_BRANDS}",
                            displayText = CategoryNames.ALL_BRANDS,
                            categoryPathIdentifier = "featured|${CategoryPathIdentifiers.ALL_BRANDS}",
                        ),
                    ),
                ),
            ),
        )
    }

    private fun accordionCardComponent(
        sectionId: String,
        title: String,
        subComponents: List<NavigationComponent>,
    ): NavigationCardComponent {
        return NavigationCardComponent(
            accordionComponent = NavigationAccordionComponent(
                uniqueIdentifier = "${sectionId}_accordion",
                visibility = VISIBLE,
                title = SlateTextElement(text = title),
                subComponents = subComponents,
            ),
        )
    }

    private fun textComponent(
        identifier: String,
        displayText: String,
        categoryPathIdentifier: String?,
        url: String = "/category/$categoryPathIdentifier",
    ): NavigationComponent {
        return NavigationComponent(
            uniqueIdentifier = identifier,
            visibility = VISIBLE,
            textLink = NavigationTextLink(
                text = SlateTextElement(text = displayText),
                url = url,
                categoryPathIdentifier = categoryPathIdentifier,
            ),
        )
    }

    private fun textWithImageComponent(
        identifier: String,
        displayText: String,
        imageUrl: String,
        url: String,
        categoryPathIdentifier: String? = null,
    ): NavigationComponent {
        return NavigationComponent(
            uniqueIdentifier = identifier,
            visibility = VISIBLE,
            textWithImageLink = NavigationTextWithImageLink(
                text = displayText,
                image = Image(url = imageUrl),
                url = url,
                categoryPathIdentifier = categoryPathIdentifier,
            ),
        )
    }

    private fun itemData(
        identifier: String,
        displayText: String,
        categoryPathIdentifier: String?,
        url: String = "/category/$categoryPathIdentifier",
        hardcodedImageUrl: String? = null,
        identifiersForAssignment: List<String> = listOf(),
    ): FeaturedNavItemData {
        return FeaturedNavItemData(
            identifier = identifier,
            displayText = displayText,
            url = url,
            nestedNavigationCardIdentifier = null,
            categoryPathIdentifier = categoryPathIdentifier,
            hardcodedImageUrl = hardcodedImageUrl,
            identifiersForAssignment = identifiersForAssignment,
        )
    }

    private fun category(pathIdentifier: String): Category = Category(
        pathIdentifier = pathIdentifier,
        name = pathIdentifier.substringAfterLast("|"),
    )
}
