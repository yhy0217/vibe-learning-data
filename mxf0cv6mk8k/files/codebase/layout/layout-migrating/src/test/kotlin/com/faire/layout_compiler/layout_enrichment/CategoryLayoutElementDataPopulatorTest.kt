package com.faire.layout_compiler.layout_enrichment

import com.faire.browse.util.BrowseCategoryUtil
import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.BRAND_INSIGHTS_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.INSIDER_EARLY_ACCESS
import com.faire.category.CategoryPathIdentifiers.NEW_ARRIVALS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.category.ShowroomCategoriesProvider
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderDataWithCategoryTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_INSIGHTS_OPTION_HERO_IMAGE_TOKEN = "option_hero_image"
private const val BRAND_INSIGHTS_PRODUCT_IMAGE_TOKEN = "product_image"
private const val BRAND_INSIGHTS_PRODUCT_TOKEN = "p_brand_insights"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryLayoutElementDataPopulatorTest {

    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val categoryTreeService = mockk<CategoryTreeService>(relaxed = true)
    private val navigationTreeService = mockk<NavigationTreeService>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val showroomCategoriesProvider = mockk<ShowroomCategoriesProvider>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val browseCategoryUtil = mockk<BrowseCategoryUtil>(relaxed = true)
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>(relaxed = true)
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>()

    private val productImageFallbackFetcher = mockk<VisualNavCategoryTileProductImageFallbackFetcher>(relaxed = true)

    private val visualNavCategoryTileResolver = VisualNavCategoryTileResolver(
        navigationTreeService,
        productImageFallbackFetcher,
    )

    private val populator = CategoryLayoutElementDataPopulator(
        actionScopedRequestInformation = actionScopedRequestInformation,
        categoryTreeService = categoryTreeService,
        navigationTreeService = navigationTreeService,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        showroomCategoriesProvider = showroomCategoriesProvider,
        settings = settings,
        stringTranslator = stringTranslator,
        browseCategoryUtil = browseCategoryUtil,
        categoryCtaLinkUtil = categoryCtaLinkUtil,
        layoutEntitiesProvider = layoutEntitiesProvider,
        visualNavCategoryTileResolver = visualNavCategoryTileResolver,
    )

    private val pathIdentifier = "home_living|bedding"
    private val category = Category(
        pathIdentifier = pathIdentifier,
        name = "Bedding",
        urlId = "home-living-bedding",
        type = Category.Type.PRODUCT,
        images = listOf(
            Image(
                token = "img_token",
                url = "https://example.com/image.jpg",
                tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
            ),
        ),
    )

    @BeforeEach
    fun setUp() {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier, any()) } returns category
        every { navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier) } returns listOf(category)
        every { categoryCtaLinkUtil.getCtaLink(any<List<Category>>()) } returns "/shop/home-living-bedding"
        every { actionScopedRequestInformation.getOrThrow() } returns mockk {
            every { isMobileApp } returns false
        }
        every { navigationTreeService.getBackingCategoriesForNavigationNodePathId(any(), any()) } returns setOf()
    }

    @Test
    fun `mobile app + mobile visual nav carousel returns SQUARE`() {
        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = pathIdentifier,
        )

        assertThat(result.variant).isEqualTo(CategoryTile.CategoryTileVariant.SQUARE)
    }

    @Test
    fun `mobile app + new_products path identifier returns SQUARE`() {
        val newProductsPath = "$NEW_PRODUCTS|some_category"
        setupCategory(newProductsPath)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = "other_event",
            pathIdentifier = newProductsPath,
        )

        assertThat(result.variant).isEqualTo(CategoryTile.CategoryTileVariant.SQUARE)
    }

    @Test
    fun `mobile app + new_brands path identifier returns SQUARE`() {
        val newBrandsPath = "$NEW_BRANDS|some_category"
        setupCategory(newBrandsPath)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = "other_event",
            pathIdentifier = newBrandsPath,
        )

        assertThat(result.variant).isEqualTo(CategoryTile.CategoryTileVariant.SQUARE)
    }

    @Test
    fun `mobile app + all_brands path identifier returns SQUARE`() {
        val allBrandsPath = "$ALL_BRANDS|some_category"
        setupCategory(allBrandsPath)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = "other_event",
            pathIdentifier = allBrandsPath,
        )

        assertThat(result.variant).isEqualTo(CategoryTile.CategoryTileVariant.SQUARE)
    }

    @Test
    fun `mobile app + insider_early_access path identifier returns SQUARE`() {
        setupCategory(INSIDER_EARLY_ACCESS)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = "other_event",
            pathIdentifier = INSIDER_EARLY_ACCESS,
        )

        assertThat(result.variant).isEqualTo(CategoryTile.CategoryTileVariant.SQUARE)
    }

    @Test
    fun `non-visual-nav carousel on mobile returns null`() {
        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = "some_other_event",
            pathIdentifier = pathIdentifier,
        )

        assertThat(result.variant).isNull()
    }

    @Test
    fun `mobile app + direct nav + visual nav event uses SQUARE_CATEGORY_IMAGE_TAG image`() {
        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,

            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = pathIdentifier,
        )

        assertThat(result.image?.url).isEqualTo("https://example.com/image.jpg")
    }

    @Test
    fun `mobile app + visual nav event falls back to product image when category has no curated image`() {
        val c4PathIdentifier = "home_living|kitchen|cooking_bakeware|bakeware"
        val c4Category = Category(
            pathIdentifier = c4PathIdentifier,
            name = "Bakeware",
            urlId = "home-living-kitchen-cooking-bakeware-bakeware",
            type = Category.Type.PRODUCT,
        )
        every { navigationTree.findCategoryByPathIdentifier(c4PathIdentifier, any()) } returns c4Category
        every { navigationTree.findPathCategoriesByPathIdentifier(c4PathIdentifier) } returns listOf(c4Category)
        every { productImageFallbackFetcher.getFallbackFrontImage(c4PathIdentifier, navigationTree) } returns
            Image(token = "product_img", url = "https://example.com/product.jpg")

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = c4PathIdentifier,
        )

        assertThat(result.image?.url).isEqualTo("https://example.com/product.jpg")
    }

    @Test
    fun `mobile app + direct nav + visual nav event falls back to backing category image when no square image`() {
        // bestsellers|c1 paths use backing category images per VisualNavCategoryTileResolver
        val bestsellersPath = "$BESTSELLERS|home_living"
        val categoryWithoutSquareImage = Category(
            pathIdentifier = bestsellersPath,
            name = "Home & Living",
            urlId = "bestsellers-home-living",
            images = listOf(
                Image(
                    token = "other_img_token",
                    url = "https://example.com/other-image.jpg",
                    tags = listOf("some_other_tag"),
                ),
            ),
        )
        every { navigationTree.findCategoryByPathIdentifier(bestsellersPath, any()) } returns categoryWithoutSquareImage
        every { navigationTree.findPathCategoriesByPathIdentifier(bestsellersPath) } returns listOf(categoryWithoutSquareImage)

        val backingCategory = Category(
            pathIdentifier = "home_living",
            name = "Home & Living",
            urlId = "home-living",
            images = listOf(
                Image(
                    token = "backing_img_token",
                    url = "https://example.com/backing-square-image.jpg",
                    tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
                ),
            ),
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(bestsellersPath, navigationTree)
        } returns setOf(backingCategory)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,

            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = bestsellersPath,
        )

        assertThat(result.image?.url).isEqualTo("https://example.com/backing-square-image.jpg")
    }

    @Test
    fun `mobile app + direct nav + visual nav event falls back to backing category image for new_brands`() {
        // new_brands paths use backing category images per VisualNavCategoryTileResolver
        val newBrandsPath = "$NEW_BRANDS|home_living"
        val categoryWithoutSquareImage = Category(
            pathIdentifier = newBrandsPath,
            name = "Home & Living",
            urlId = "new-brands-home-living",
            images = listOf(
                Image(
                    token = "other_img_token",
                    url = "https://example.com/other-image.jpg",
                    tags = listOf("some_other_tag"),
                ),
            ),
        )
        every { navigationTree.findCategoryByPathIdentifier(newBrandsPath, any()) } returns categoryWithoutSquareImage
        every { navigationTree.findPathCategoriesByPathIdentifier(newBrandsPath) } returns listOf(categoryWithoutSquareImage)

        val backingCategory = Category(
            pathIdentifier = "home_living",
            name = "Home & Living",
            urlId = "home-living",
            images = listOf(
                Image(
                    token = "backing_img_token",
                    url = "https://example.com/backing-square-image.jpg",
                    tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
                ),
            ),
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(newBrandsPath, navigationTree)
        } returns setOf(backingCategory)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,

            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = newBrandsPath,
        )

        assertThat(result.image?.url).isEqualTo("https://example.com/backing-square-image.jpg")
    }

    @Test
    fun `mobile app + direct nav + visual nav event falls back to backing category image for new_arrivals`() {
        // new_arrivals paths use backing category images per VisualNavCategoryTileResolver
        val newArrivalsPath = "$NEW_ARRIVALS|home_living"
        val categoryWithoutSquareImage = Category(
            pathIdentifier = newArrivalsPath,
            name = "Home & Living",
            urlId = "new-arrivals-home-living",
            images = listOf(
                Image(
                    token = "other_img_token",
                    url = "https://example.com/other-image.jpg",
                    tags = listOf("some_other_tag"),
                ),
            ),
        )
        every { navigationTree.findCategoryByPathIdentifier(newArrivalsPath, any()) } returns categoryWithoutSquareImage
        every {
            navigationTree.findPathCategoriesByPathIdentifier(newArrivalsPath)
        } returns listOf(categoryWithoutSquareImage)

        val backingCategory = Category(
            pathIdentifier = "home_living",
            name = "Home & Living",
            urlId = "home-living",
            images = listOf(
                Image(
                    token = "backing_img_token",
                    url = "https://example.com/backing-square-image.jpg",
                    tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
                ),
            ),
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(newArrivalsPath, navigationTree)
        } returns setOf(backingCategory)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = newArrivalsPath,
        )

        assertThat(result.image?.url).isEqualTo("https://example.com/backing-square-image.jpg")
    }

    @Test
    fun `mobile app + direct nav + navigating from c2 bestsellers shows subcategory name not Bestsellers`() {
        val navigateFromPath = "apparel|women|$BESTSELLERS"
        val navigateToPath = "apparel|women|dresses|$BESTSELLERS"
        val backingCategoryPath = "apparel|women|dresses"

        val navigateFromCategory = Category(
            pathIdentifier = navigateFromPath,
            name = "Bestsellers",
            urlId = "apparel-women-bestsellers",
        )
        val navigateToCategory = Category(
            pathIdentifier = navigateToPath,
            name = "Bestsellers",
            urlId = "apparel-women-dresses-bestsellers",
        )
        val backingCategory = Category(
            pathIdentifier = backingCategoryPath,
            name = "Dresses",
            urlId = "apparel-women-dresses",
        )
        every { navigationTree.findCategoryByPathIdentifier(navigateToPath, any()) } returns navigateToCategory
        every { navigationTree.findCategoryByPathIdentifier(navigateFromPath, any()) } returns navigateFromCategory
        every { navigationTree.findPathCategoriesByPathIdentifier(navigateToPath) } returns listOf(navigateToCategory)
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(navigateToPath, navigationTree)
        } returns setOf(backingCategory)

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = navigateToPath,
            categoryPageIdentifier = navigateFromPath,
        )

        assertThat(result.name).isEqualTo("Dresses")
    }

    @Test
    fun `flash deals tile navigates to flash-sale URL`() {
        val flashDealsPath = "sale|$FLASH_DEALS"
        val flashDealsCategory = Category(
            pathIdentifier = flashDealsPath,
            name = "Flash Deals",
            urlId = "flash-deals",
            images = listOf(Image(token = "img", url = "https://example.com/flash.jpg", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG))),
        )
        every { navigationTree.findCategoryByPathIdentifier(flashDealsPath, any()) } returns flashDealsCategory
        every { navigationTree.findPathCategoriesByPathIdentifier(flashDealsPath) } returns listOf(flashDealsCategory)
        every { categoryCtaLinkUtil.getFlashDealCtaLinkUrl() } returns "https://faire.com/flash-sale".toHttpUrl()

        val result = toCategoryPageCategoryTile(
            platform = LayoutElement.Platform.APP,
            onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
            pathIdentifier = flashDealsPath,
        )

        assertThat(result.ctaLink).isEqualTo("/flash-sale")
    }

    @Test
    fun `brand insights tile prefers direct product image over option hero`() {
        val result = toHomepageBrandInsightsCategoryTile(
            layoutProduct = layoutProduct(
                images = listOf(brandInsightsImage(BRAND_INSIGHTS_PRODUCT_IMAGE_TOKEN, Image.Type.PRODUCT)),
                optionImages = listOf(brandInsightsImage(BRAND_INSIGHTS_OPTION_HERO_IMAGE_TOKEN, Image.Type.HERO)),
            ),
        )

        assertThat(result.image?.token).isEqualTo(BRAND_INSIGHTS_PRODUCT_IMAGE_TOKEN)
    }

    @Test
    fun `brand insights tile falls back to option image when product has no direct images`() {
        val result = toHomepageBrandInsightsCategoryTile(
            layoutProduct = layoutProduct(
                optionImages = listOf(brandInsightsImage(BRAND_INSIGHTS_OPTION_HERO_IMAGE_TOKEN, Image.Type.HERO)),
            ),
        )

        assertThat(result.image?.token).isEqualTo(BRAND_INSIGHTS_OPTION_HERO_IMAGE_TOKEN)
    }

    @Test
    fun `homepage tiles skip showroom when the showroom node is missing from the navigation tree`() {
        every { showroomCategoriesProvider.getShowroomC1Category(null, navigationTree) } returns null
        every { categoryCtaLinkUtil.getCtaLinkUrl(listOf(category), null) } returns
            "https://faire.com/category/home-living-bedding".toHttpUrl()
        val recoveryKeys = listOf(SHOWROOM, pathIdentifier)
        val context = mockk<LayoutCompilerContext> {
            every { displayPage } returns LayoutElement.DisplayPage.HOMEPAGE
            every { defaultContainerTileLimit } returns recoveryKeys.size
            every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } returns recoveryKeys
            every { requestInformation.isMobileApp } returns false
        }

        val result = populator.toCategoryTilesMap(
            retailerToken = null,
            recommenderData = TestVariantRecommenderData(onClickEventName = null, recoveryKeys = recoveryKeys),
            navigationTree = navigationTree,
            refRequestId = "request-id",
            context = context,
        )

        assertThat(result.keys).containsExactly(pathIdentifier)
    }

    private fun toCategoryPageCategoryTile(
        platform: LayoutElement.Platform,
        onClickEventName: String?,
        pathIdentifier: String,
        categoryPageIdentifier: String? = null,
    ): CategoryTile {
        val context = mockk<LayoutCompilerContext> {
            every { this@mockk.platform } returns platform
            every { displayPage } returns LayoutElement.DisplayPage.CATEGORY_PAGE
            every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } returns listOf(pathIdentifier)
        }

        val recommenderData = if (categoryPageIdentifier != null) {
            TestVisualNavRecommenderData(
                layoutElement = LayoutElement(
                    onClickEventName = onClickEventName,
                    categoryPageIdentifier = categoryPageIdentifier,
                ),
                recoveryKeys = listOf(pathIdentifier),
            )
        } else {
            TestVariantRecommenderData(
                onClickEventName = onClickEventName,
                recoveryKeys = listOf(pathIdentifier),
            )
        }

        return populator.toCategoryPageCategoryTile(
            navigationTree = navigationTree,
            pathIdentifier = pathIdentifier,
            recommenderData = recommenderData,
            context = context,
        )
    }

    private fun toHomepageBrandInsightsCategoryTile(layoutProduct: LayoutProduct): CategoryTile {
        val brandInsightsPathIdentifier = "$BRAND_INSIGHTS_PATH_IDENTIFIER|$BRAND_INSIGHTS_PRODUCT_TOKEN"
        every { layoutEntitiesProvider.getLayoutProducts(listOf(BRAND_INSIGHTS_PRODUCT_TOKEN.toToken())) } returns
            listOf(layoutProduct)
        every { showroomCategoriesProvider.getShowroomC1Category(null, navigationTree) } returns
            Category(pathIdentifier = "showroom")
        every { stringTranslator.get("categories.my_brands") } returns "Brand Updates"

        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        val urlFactory = mockk<UrlFactory>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { urlFactory.myBrandsUpdates() } returns "https://faire.com/brands/updates".toHttpUrl()

        val context = mockk<LayoutCompilerContext> {
            every { displayPage } returns LayoutElement.DisplayPage.HOMEPAGE
            every { defaultContainerTileLimit } returns 1
            every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } returns listOf(brandInsightsPathIdentifier)
        }

        return populator.toCategoryTilesMap(
            retailerToken = null,
            recommenderData = TestVariantRecommenderData(
                onClickEventName = null,
                recoveryKeys = listOf(brandInsightsPathIdentifier),
            ),
            navigationTree = navigationTree,
            refRequestId = "request-id",
            context = context,
        ).getValue(brandInsightsPathIdentifier)
    }

    private fun layoutProduct(
        images: List<Image> = listOf(),
        optionImages: List<Image> = listOf(),
    ): LayoutProduct {
        return LayoutProduct(
            token = BRAND_INSIGHTS_PRODUCT_TOKEN,
            images = images,
            options = listOf(LayoutProductOption(images = optionImages)),
        )
    }

    private fun brandInsightsImage(
        token: String,
        type: Image.Type,
    ): Image {
        return Image(
            token = token,
            type = type,
            url = "https://example.com/$token.jpg",
        )
    }

    private fun setupCategory(newPathIdentifier: String) {
        val cat = category.copy(pathIdentifier = newPathIdentifier, urlId = newPathIdentifier.replace("|", "-"))
        every { navigationTree.findCategoryByPathIdentifier(newPathIdentifier, any()) } returns cat
        every { navigationTree.findPathCategoriesByPathIdentifier(newPathIdentifier) } returns listOf(cat)
    }
}

private data class TestVariantRecommenderData(
    override val identifier: String? = "test_carousel",
    override val recommenderClassName: String? = "TestRecommender",
    override val onClickEventName: String?,
    override var recoveryKeys: List<String>,
    override val textColor: String? = null,
    override val type: ComponentType = ComponentType.SMALL_CATEGORY_TILE,
) : RecommenderDataWithCategoryTiles

private data class TestVisualNavRecommenderData(
    override val layoutElement: LayoutElement,
    override val layoutElementIdentifier: String? = null,
    override val layoutElementRecommenderClassName: String? = null,
    override var recoveryKeys: List<String>,
    override val textColor: String? = null,
) : RecommenderDataWithCategoryTiles, LayoutElementRecommenderDataInterface
