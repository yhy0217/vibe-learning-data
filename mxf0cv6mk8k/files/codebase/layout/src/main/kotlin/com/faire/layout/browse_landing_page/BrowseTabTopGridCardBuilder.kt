package com.faire.layout.browse_landing_page

import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_BESTSELLERS
import com.faire.category.CategoryUrlIds.C1_CUSTOM_PRODUCTS
import com.faire.category.CategoryUrlIds.C1_LOCAL_PRODUCTS
import com.faire.category.CategoryUrlIds.C1_NEW_BRANDS
import com.faire.category.CategoryUrlIds.C1_NEW_PRODUCTS
import com.faire.category.CategoryUrlIds.C1_SALE
import com.faire.category.CategoryUrlIds.C1_TRENDING_PRODUCTS
import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationLinkConstants.FAIRE_SOURCE_IDENTIFIER
import com.faire.category.navigation.NavigationTreeService
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.session.SessionDataProvider
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting
import com.faire.images.ImageTags.C1_NAVIGATION_THUMBNAIL_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.navigation.ActiveNavigationExperimentKeyValues.CUSTOM_HUB
import com.faire.navigation.ActiveNavigationExperimentKeyValues.FAIRE_SOURCE_MOBILE_BROWSE
import com.faire.navigation.ActiveNavigationExperimentKeyValues.SALE_FLASH
import com.faire.navigation.ActiveNavigationExperimentKeyValues.SALE_HUB
import com.faire.navigation.ActiveNavigationExperimentKeyValues.SALE_WAREHOUSE
import com.faire.navigation.Link
import com.faire.navigation.Text
import com.faire.navigation.ValidatedNavigationCard
import com.faire.navigation.ValidatedNavigationComponent.TextLinkWithImage
import com.faire.navigation.utils.PromotionHubUtils
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationExperimentKey
import com.faire.retailers.insights.LayoutBrandUpdatesEntrypointDataLoader
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BROWSE_TAB_TOP_GRID_CARD_IDENTIFIER = "browse_tab_top_grid_card"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
object BrowseTabTopGridImages {
    val placeholderImage =
        "$FASTLY_CDN_BASE_URL/f17989bac0702d154c656ef1434ab4a48891df322cccb6b138036f81cba505e9.jpeg"

    val faireSourceImage =
        "$FASTLY_CDN_BASE_URL/ceab37076f69f23a861b5672c2b4d07a433694ca86e4b804982b38c50626f956.png"

    val flashSaleImage =
        "$FASTLY_CDN_BASE_URL/b84ba7043af9fd8fe3c7701eb901d8aa5665d4d3b8aa19ddc69e1ceed245ecc1.jpeg"

    /**
     * Resolves a C1 navigation image URL from the category's DB-stored image (tagged [tag]).
     */
    fun resolveC1NavigationImageUrl(category: Category?, tag: String): String =
        category?.getFirstImageByTags(listOf(tag))?.url ?: placeholderImage
}

/**
 * Builds the mobile Browse tab's expandable top grid navigation card, consumed by
 * `BrowseTabTopGridProducerRecommender` directly (via
 * `NavigationDataClassMapper.mapNavigationCardToProto()`).
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabTopGridCardBuilder @Inject internal constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val brandUpdatesEntrypointDataLoader: LayoutBrandUpdatesEntrypointDataLoader,
    private val navigationTreeService: NavigationTreeService,
) {
    fun getBrowseTabTopGridCard(): ValidatedNavigationCard {
        val unfilteredNavigationTree = navigationTreeService.getUnfilteredTree()
        val tiles = (
            listOfNotNull(
                getBrandUpdatesLink(),
                getC1TextLink(
                    urlId = C1_BESTSELLERS,
                    unfilteredNavigationTree = unfilteredNavigationTree,
                ),
                getC1TextLink(
                    urlId = C1_TRENDING_PRODUCTS,
                    unfilteredNavigationTree = unfilteredNavigationTree,
                ),
                getC1TextLink(
                    urlId = C1_LOCAL_PRODUCTS,
                    unfilteredNavigationTree = unfilteredNavigationTree,
                ),
                getC1TextLink(
                    urlId = C1_NEW_BRANDS,
                    unfilteredNavigationTree = unfilteredNavigationTree,
                ),
                getC1TextLink(
                    urlId = C1_NEW_PRODUCTS,
                    unfilteredNavigationTree = unfilteredNavigationTree,
                ),
            ) + getSaleLinks(unfilteredNavigationTree) + listOfNotNull(
                getCustomHubLink(unfilteredNavigationTree),
                getFaireSourceBrowseLink(),
            ) + getPromotionHubLinks()
            ).map { it.preferSquareCategoryTilesImage(unfilteredNavigationTree) }
        return ValidatedNavigationCard(
            uniqueIdentifier = BROWSE_TAB_TOP_GRID_CARD_IDENTIFIER,
            subComponents = tiles,
        )
    }

    private fun getBrandUpdatesLink(): TextLinkWithImage? {
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: return null
        if (!brandUpdatesEntrypointDataLoader.hasAnyBrandUpdates(retailerToken)) {
            return null
        }
        val url = sduiNavigationLinkResolver.resolveLink(
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .myBrandsUpdates(),
        )

        return TextLinkWithImage(
            identifier = BRAND_UPDATES_IDENTIFIER,
            text = Text(textStringResourceKey = "categories.my_brands"),
            image = Image(url = BrowseTabTopGridImages.placeholderImage),
            link = Link(url = url),
        )
    }

    private fun getPromotionHubLinks(): List<TextLinkWithImage> {
        return PromotionHubUtils.promotionHubList.map { hub ->
            TextLinkWithImage(
                identifier = hub.navigationPath.toSnakeCaseIdentifier(),
                text = Text(textStringResourceKey = hub.textStringResourceKey),
                image = hub.image,
                link = Link(
                    navigationPath = hub.navigationPath,
                ),
                experimentKeyValues = hub.experimentKeyValues,
            )
        }
    }

    private fun getFaireSourceBrowseLink(): TextLinkWithImage {
        return TextLinkWithImage(
            identifier = FAIRE_SOURCE_IDENTIFIER,
            text = Text(textStringResourceKey = "fulfilled_by_faire.faire_source.product_name"),
            image = Image(url = BrowseTabTopGridImages.faireSourceImage),
            link = Link(
                url = urlFactoryBuilderProvider.get()
                    .build(viewOnTheWeb = true)
                    .faireSourceShopPage()
                    .getRelative(),
            ),
            experimentKeyValues = setOf(FAIRE_SOURCE_MOBILE_BROWSE.toPair()),
        )
    }

    private fun getCustomHubLink(unfilteredNavigationTree: CategoryTree): TextLinkWithImage? {
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: return null
        if (!settings.get(retailerToken, CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123)) return null
        return getC1TextLink(
            urlId = C1_CUSTOM_PRODUCTS,
            unfilteredNavigationTree = unfilteredNavigationTree,
            experimentKeyValues = CUSTOM_HUB.toPair(),
        )
    }

    private fun getC1TextLink(
        unfilteredNavigationTree: CategoryTree,
        urlId: String,
        experimentKeyValues: Pair<NavigationExperimentKey, String>? = null,
    ): TextLinkWithImage? {
        val category = unfilteredNavigationTree.findCategoryByNavigationPath(urlId) ?: return null
        return BrowseTabC1Links.buildC1TextLink(
            category = category,
            identifier = urlId.toSnakeCaseIdentifier(),
            experimentKeyValues = experimentKeyValues,
        )
    }

    private fun getSaleLinks(unfilteredNavigationTree: CategoryTree): List<TextLinkWithImage> {
        val saleHub = unfilteredNavigationTree.findCategoryByNavigationPath(C1_SALE)
        return listOf(
            TextLinkWithImage(
                identifier = "sale_hub",
                text = Text(textStringResourceKey = "categories.sale"),
                image = Image(
                    url = BrowseTabTopGridImages.resolveC1NavigationImageUrl(saleHub, C1_NAVIGATION_THUMBNAIL_IMAGE_TAG),
                ),
                link = Link(
                    navigationPath = C1_SALE,
                ),
                experimentKeyValues = setOf(SALE_HUB.toPair()),
            ),
            TextLinkWithImage(
                identifier = "flash_sale",
                text = Text(textStringResourceKey = "categories.sale"),
                image = Image(url = BrowseTabTopGridImages.flashSaleImage),
                link = Link(
                    url = "/flash-sale",
                ),
                experimentKeyValues = setOf(SALE_FLASH.toPair()),
            ),
            TextLinkWithImage(
                identifier = "warehouse_sale",
                text = Text(textStringResourceKey = "categories.warehouse_sale"),
                image = Image(
                    url = settings.get(SeasonalWarehouseSaleSetting.WAREHOUSE_NAVIGATION_LINK_THUMBNAIL_URL),
                ),
                link = Link(
                    url = settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_CTA_LINK),
                ),
                experimentKeyValues = setOf(SALE_WAREHOUSE.toPair()),
            ),
        )
    }

    /**
     * Substitutes the tile's image with the category's `square_category_tiles`-tagged image when one
     * exists, so navigation tiles render with their surface-specific square art instead of the
     * default thumbnail.
     */
    private fun TextLinkWithImage.preferSquareCategoryTilesImage(
        unfilteredNavigationTree: CategoryTree,
    ): TextLinkWithImage {
        val navigationPath = link?.navigationPath ?: return this
        val category = unfilteredNavigationTree.findCategoryByNavigationPath(navigationPath) ?: return this
        val taggedImage = category.getFirstImageByTags(listOf(SQUARE_CATEGORY_IMAGE_TAG)) ?: return this
        return copy(image = taggedImage)
    }
}
