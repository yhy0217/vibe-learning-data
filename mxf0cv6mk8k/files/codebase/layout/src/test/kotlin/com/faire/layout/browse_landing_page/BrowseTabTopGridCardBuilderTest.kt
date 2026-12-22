package com.faire.layout.browse_landing_page

import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_CUSTOM_PRODUCTS
import com.faire.category.CategoryUrlIds.C1_LOCAL_PRODUCTS
import com.faire.category.navigation.NavigationTreeService
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.localization.LocaleKey
import com.faire.navigation.ActiveNavigationExperimentKeyValues.CUSTOM_HUB
import com.faire.navigation.ValidatedNavigationComponent.TextLinkWithImage
import com.faire.proto.data.Category
import com.faire.retailers.insights.LayoutBrandUpdatesEntrypointDataLoader
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = "r_browse_tab".toToken<RETAILER>()

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTopGridCardBuilderTest {
    private val settings = mockk<Settings> {
        every { get(SeasonalWarehouseSaleSetting.WAREHOUSE_NAVIGATION_LINK_THUMBNAIL_URL) } returns
            "https://cdn.faire.com/warehouse.jpeg"
        every { get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/warehouse-sale"
        every { get(RETAILER_TOKEN, CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123) } returns true
    }
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns mockk<SessionData> {
            every { retailerToken } returns RETAILER_TOKEN
        }
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get().build(viewOnTheWeb = true).faireSourceShopPage() } returns
            "https://www.faire.com/faire-source".toHttpUrl()
    }
    private val navigationTreeService = mockk<NavigationTreeService>()

    private val builder = BrowseTabTopGridCardBuilder(
        settings = settings,
        sessionDataProvider = sessionDataProvider,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(),
        brandUpdatesEntrypointDataLoader = mockk<LayoutBrandUpdatesEntrypointDataLoader> {
            every { hasAnyBrandUpdates(RETAILER_TOKEN) } returns false
        },
        navigationTreeService = navigationTreeService,
    )

    @Test
    fun `adds the Custom tile right after the Sale tiles when the Custom node exists`() {
        every { navigationTreeService.getUnfilteredTree() } returns treeOf(
            c1(urlId = C1_LOCAL_PRODUCTS, pathIdentifier = "local"),
            c1(urlId = C1_CUSTOM_PRODUCTS, pathIdentifier = "custom"),
        )

        val tiles = builder.getBrowseTabTopGridCard().subComponents.filterIsInstance<TextLinkWithImage>()

        assertThat(tiles.map { it.identifier }).containsSequence("warehouse_sale", "custom")
        val customTile = tiles.single { it.identifier == "custom" }
        assertThat(customTile.link?.navigationPath).isEqualTo(C1_CUSTOM_PRODUCTS)
        assertThat(customTile.text.localizedText).isEqualTo(C1_CUSTOM_PRODUCTS)
        assertThat(customTile.experimentKeyValues).containsExactly(CUSTOM_HUB.toPair())
    }

    @Test
    fun `omits the Custom tile when the Custom node is not in the tree`() {
        every { navigationTreeService.getUnfilteredTree() } returns treeOf(
            c1(urlId = C1_LOCAL_PRODUCTS, pathIdentifier = "local"),
        )

        val tiles = builder.getBrowseTabTopGridCard().subComponents.filterIsInstance<TextLinkWithImage>()

        assertThat(tiles.map { it.identifier }).contains("local").doesNotContain("custom")
    }

    @Test
    fun `omits the Custom tile when the Custom hub entrypoints toggle is off`() {
        every { settings.get(RETAILER_TOKEN, CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123) } returns false
        every { navigationTreeService.getUnfilteredTree() } returns treeOf(
            c1(urlId = C1_LOCAL_PRODUCTS, pathIdentifier = "local"),
            c1(urlId = C1_CUSTOM_PRODUCTS, pathIdentifier = "custom"),
        )

        val tiles = builder.getBrowseTabTopGridCard().subComponents.filterIsInstance<TextLinkWithImage>()

        assertThat(tiles.map { it.identifier }).contains("local").doesNotContain("custom")
    }

    private fun c1(urlId: String, pathIdentifier: String): Category {
        return Category(
            name = urlId,
            urlId = urlId,
            pathIdentifier = pathIdentifier,
            treeLevel = 1,
        )
    }

    private fun treeOf(vararg categories: Category): CategoryTree {
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = categories.toList(),
            personalizedCategoriesProvider = { listOf() },
            name = "test",
        )
    }
}
