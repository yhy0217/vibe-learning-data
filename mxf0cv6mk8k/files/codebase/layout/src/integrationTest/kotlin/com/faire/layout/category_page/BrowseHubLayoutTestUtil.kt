package com.faire.layout.category_page

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_MOBILE_SIMPLE_TEXT_BANNER_RECOMMENDER
import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toSnakeCase
import com.faire.common.toToken
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.carouselCopy
import com.faire.layout.carouselProductTokens
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.persistence.DbProductOptionTable
import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.FlashSale
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUINavigationTreeRequest
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.data.WebClientSize
import com.faire.search.TestSearchServiceClient
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import kotlin.reflect.jvm.jvmName

@Singleton
internal class BrowseHubLayoutTestUtil @Inject constructor(
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
    private val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
    private val taskRunner: TestTaskRunner,
    private val categoryPageLayoutGenerator: CategoryPageLayoutGenerator,
    private val testSetupHelper: TestSetupHelper,
    private val searchServiceClient: TestSearchServiceClient,
    private val transactor: Transactor,
    private val clock: TestClock,
) {
    fun getCategoryPageLayout(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        isMobile: Boolean = false,
    ): List<LayoutElement> {
        refreshCategoryPageLayout(retailer = retailer, isMobile = isMobile)
        val request = CategoryPageLayoutRequest(
            pathIdentifier = pathIdentifier,
            pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
        )

        val layoutElements = if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient {
                retailer.getCategoryPageLayout(request).layoutElements
            }
        } else {
            actionScopedRequestInformationProvider.asWebBrowser {
                retailer.getCategoryPageLayout(request).layoutElements
            }
        }
        return layoutElements
    }

    fun getCategoryPageLayoutByRecommenderClassName(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        platform: Platform,
        recommenderClassName: String,
    ): LayoutElement {
        return getCategoryPageLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = platform == APP,
        ).single { it.recommenderClassName == recommenderClassName }
    }

    fun getSDUICategoryPageViewLayout(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        isMobile: Boolean = false,
        shouldRefresh: Boolean = true,
    ): ViewLayout {
        if (shouldRefresh) {
            refreshCategoryPageLayout(retailer = retailer, isMobile = isMobile)
        }

        val viewLayout = if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient {
                retailer.inSession {
                    layoutBrowseAndCategoryPageAction.browsePage(
                        navigationPath = pathIdentifier,
                        filterKeys = listOf(),
                    )
                }
            }
        } else {
            actionScopedRequestInformationProvider.asWebBrowser {
                retailer.inSession {
                    layoutBrowseAndCategoryPageAction.browsePage(
                        navigationPath = pathIdentifier,
                        filterKeys = listOf(),
                    )
                }
            }
        }
        return viewLayout
    }

    private fun refreshCategoryPageLayout(
        retailer: RetailerUserTester,
        isMobile: Boolean,
    ) {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient {
                retailer.inSession {
                    categoryPageLayoutGenerator.generateLayoutElements(
                        identifier = retailer.token.id,
                        isAsyncGeneration = false,
                    )
                }
            }
        } else {
            actionScopedRequestInformationProvider.asWebBrowser {
                retailer.inSession {
                    categoryPageLayoutGenerator.generateLayoutElements(
                        identifier = retailer.token.id,
                        isAsyncGeneration = false,
                    )
                }
            }
        }
    }

    fun getSDUICategoryPageLayout(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        isMobile: Boolean = false,
    ): List<Component> {
        return getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = isMobile,
        ).getComponents()
    }

    fun getSDUICategoryPageViewLayoutWithPlacement(
        retailer: RetailerUserTester,
        navigationPath: String,
        placement: ViewLayoutPlacement,
    ): ViewLayout {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        return actionScopedRequestInformationProvider.asWebBrowser {
            retailer.inSession {
                layoutBrowseAndCategoryPageAction.browsePageByPlacement(
                    navigationPath = navigationPath,
                    placement = placement,
                    filterKeys = listOf(),
                    version = null,
                )
            }
        }
    }

    fun assertSDUIBrowseFullWidthTitleBanner(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        expectedMainText: String,
        expectedDescriptionText: String? = null,
        platform: Platform,
    ) {
        val isMobile = platform == APP
        val viewLayout = getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = isMobile,
        )
        val components = viewLayout.content[0].directComponents()
        val titleBannerComponents = components.filter { component ->
            component.loggingData!!.componentType == LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER.name
        }

        if (isMobile) {
            assertThat(titleBannerComponents).hasSize(1)
            val component = titleBannerComponents.single()
            val banner = component.bannerComponent!!
            assertThat(banner.title).isNull()
            assertThat(banner.subTitle).isNull()
            assertThat(banner.responsiveImages).isNotNull()
            assertThat(banner.style!!.variant).isEqualTo(BannerVariant.IMAGE_BANNER)
        } else {
            val firstBanner = titleBannerComponents[0]
            assertThat(firstBanner.viewports).containsExactly(WebClientSize.MOBILE)
            assertThat(firstBanner.bannerComponent).isNotNull()
            assertThat(firstBanner.bannerComponent!!.title).isNull()
            assertThat(firstBanner.bannerComponent!!.subTitle).isNull()
            assertThat(firstBanner.bannerComponent!!.style!!.variant).isEqualTo(BannerVariant.IMAGE_BANNER)
            assertThat(firstBanner.bannerComponent!!.responsiveImages).isNotNull()

            val secondBanner = titleBannerComponents[1]
            assertThat(secondBanner.viewports).containsExactly(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
            assertThat(secondBanner.bannerComponent).isNotNull()
            assertThat(secondBanner.bannerComponent!!.title!!.text).isEqualTo(expectedMainText)
            assertThat(secondBanner.bannerComponent!!.description.single().text).isEqualTo(expectedDescriptionText)
            assertThat(secondBanner.bannerComponent!!.style!!.variant).isEqualTo(BannerVariant.IMAGE_BANNER)

            val spacerComponent = titleBannerComponents[2]
            assertThat(spacerComponent.spacerComponent).isNotNull()
            assertThat(spacerComponent.viewports).containsOnly(WebClientSize.MOBILE)
            assertThat(spacerComponent.spacerComponent!!.verticalSpacing).isEqualTo(Spacing.R)

            val headerComponent = titleBannerComponents[3]
            assertThat(headerComponent.headerComponent).isNotNull()
            assertThat(headerComponent.viewports).containsOnly(WebClientSize.MOBILE)
            assertThat(headerComponent.headerComponent!!.title!!.text).isEqualTo(expectedMainText)
            assertThat(headerComponent.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
            assertThat(headerComponent.headerComponent!!.title!!.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(headerComponent.headerComponent!!.title!!.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerComponent.headerComponent!!.subTitle).isNull()
        }
    }

    fun assertBrowseRecentlyViewedCarousel(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        expectedRecentlyViewedProducts: List<Token<PRODUCT>>,
        platform: Platform,
    ) {
        // Recently viewed is served by the modern BrowseRecentlyViewedSduiRecommenderV2, which emits a
        // native SDUI carousel component (no longer a LayoutElement).
        val browseRecentlyViewedCarouselComponent = getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = platform == APP,
        ).getComponents().single { component ->
            component.loggingData!!.componentName!!.startsWith("browse_recently_viewed_recommender")
        }
        assertThat(browseRecentlyViewedCarouselComponent.carouselCopy()["title"]).isEqualTo("Recently viewed")
        assertThat(browseRecentlyViewedCarouselComponent.carouselProductTokens())
            .containsExactlyElementsOf(expectedRecentlyViewedProducts.map { it.id })
        assertThat(browseRecentlyViewedCarouselComponent.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_LARGE)
    }

    fun assertBrowseRecommendedBrands(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        expectedMainText: String,
        expectedOnClickEventName: String,
        recommendedBrandTokens: List<Token<BRAND>>,
        platform: Platform,
    ) {
        val isMobile = platform == APP
        val expectedPlatform = platform
        with(
            getCategoryPageLayoutByRecommenderClassName(
                retailer = retailer,
                pathIdentifier = pathIdentifier,
                platform = platform,
                recommenderClassName = BROWSE_RECOMMENDED_BRANDS_SDUI_RECOMMENDER,
            ),
        ) {
            assertThat(onClickEventName).isEqualTo(expectedOnClickEventName)
            assertThat(mainText).isEqualTo(expectedMainText)
            assertThat(mainTextColor).isEqualTo("#333333")
            assertThat(retailerIdentifier).isEqualTo(retailer.token.id)
            assertThat(type).isEqualTo(SMALL_MAKER_TILE_CAROUSEL)
            assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
            assertThat(placement).isEqualTo(BELOW_BREADCRUMB)
            assertThat(categoryPageIdentifier).isEqualTo(pathIdentifier)
            assertThat(layoutElementData).hasSize(5)
            assertThat(layoutElementData.map { it.brandTile!!.token })
                .containsExactlyInAnyOrderElementsOf(recommendedBrandTokens.map { it.id })
            assertThat(platform).isEqualTo(expectedPlatform)
        }

        val browseRecommendedBrandsCarouselComponent = getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = isMobile,
        ).getComponents().single { component ->
            component.loggingData!!.componentName!!.startsWith("browse_recommended_brands_recommender")
        }
        assertThat(browseRecommendedBrandsCarouselComponent.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_LARGE)
        assertThat(browseRecommendedBrandsCarouselComponent.carouselComponent!!.style!!.tileWidth).isEqualTo(
            CarouselStyle.TileWidth(
                fractional = CarouselStyle.FractionalTileWidth(
                    responsiveTilesPerSlide = ResponsiveFloat(
                        mobileAndAbove = 2f,
                        tabletAndAbove = 4f,
                        desktopAndAbove = 5f,
                    ),
                ),
            ),
        )
    }

    fun assertBrowseRecommendedFlashSalesSDUI(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        recommendedFlashSaleTokens: List<Token<FLASH_SALE>> = listOf(),
        platform: Platform,
    ) {
        val isMobile = platform == APP
        val flashSalesCarouselComponent = findBrowseComponentByPlatformSuffix(
            viewLayout = getSDUICategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = pathIdentifier,
                isMobile = isMobile,
            ),
            componentNamePrefix = "browse_flash_sales_recommender",
            pathIdentifier = pathIdentifier,
            platform = platform,
        )

        assertThat(flashSalesCarouselComponent.loggingData!!.componentType)
            .isEqualTo(LayoutElement.Type.SMALL_FLASH_SALE_CAROUSEL.toString())
        assertThat(flashSalesCarouselComponent.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        with(flashSalesCarouselComponent.carouselComponent!!) {
            assertThat(title!!.text).isEqualTo("Flash deals")
            assertThat(subTitle!!.text).isEqualTo(
                "Maximize your margins with the deepest discounts on product bundles from our warehouse.",
            )
            if (platform == APP) {
                assertThat(ctaButton!!.text).isNull()
            } else {
                assertThat(ctaButton!!.text).isEqualTo("Shop all")
            }
            assertThat(ctaButton!!.onClick.single().navigate!!.link).endsWith("/flash-sale")
            assertThat(tiles).extracting<Token<FLASH_SALE>> { it.loggingData!!.instanceIdentifier!!.toToken() }
                .containsAll(recommendedFlashSaleTokens)
            if (isMobile) {
                assertThat(style!!.tileWidth).isNull()
            } else {
                assertThat(style!!.tileWidth).isEqualTo(
                    CarouselStyle.TileWidth(
                        fractional = CarouselStyle.FractionalTileWidth(
                            responsiveTilesPerSlide = ResponsiveFloat(
                                mobileAndAbove = 1.15f,
                                tabletAndAbove = 2f,
                                desktopAndAbove = 3f,
                                xLargeAndAbove = 4f,
                            ),
                        ),
                    ),
                )
            }
        }
    }

    fun assertBrowseRecommendedWarehouseSalesSDUI(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        recommendedFlashSaleTokens: List<Token<FLASH_SALE>> = listOf(),
        platform: Platform,
    ) {
        val isMobile = platform == APP
        val warehouseSaleCarouselComponent = findBrowseComponentByPlatformSuffix(
            viewLayout = getSDUICategoryPageViewLayout(
                retailer = retailer,
                pathIdentifier = pathIdentifier,
                isMobile = isMobile,
            ),
            componentNamePrefix = "browse_warehouse_sale_recommender",
            pathIdentifier = pathIdentifier,
            platform = platform,
        )

        assertThat(warehouseSaleCarouselComponent.loggingData!!.componentType)
            .isEqualTo(LayoutElement.Type.WAREHOUSE_SALE_CAROUSEL.toString())
        assertThat(warehouseSaleCarouselComponent.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        with(warehouseSaleCarouselComponent.carouselComponent!!) {
            assertThat(title!!.text).isEqualTo("Warehouse Sale")
            assertThat(subTitle!!.text).isEqualTo("Save 60% on unique finds. Ends Friday.")
            if (platform == APP) {
                assertThat(ctaButton!!.text).isNull()
            } else {
                assertThat(ctaButton!!.text).isEqualTo("Shop now")
            }
            assertThat(ctaButton!!.onClick.single().navigate!!.link).endsWith("/flash-sale?seasonal-warehouse-sales=1")
            assertThat(tiles).extracting<Token<FLASH_SALE>> { it.loggingData!!.instanceIdentifier!!.toToken() }
                .containsAll(recommendedFlashSaleTokens)
            if (isMobile) {
                assertThat(style!!.tileWidth).isNull()
            } else {
                assertThat(style!!.tileWidth).isEqualTo(
                    CarouselStyle.TileWidth(
                        fractional = CarouselStyle.FractionalTileWidth(
                            responsiveTilesPerSlide = ResponsiveFloat(
                                mobileAndAbove = 1.15f,
                                tabletAndAbove = 2f,
                                desktopAndAbove = 3f,
                                xLargeAndAbove = 4f,
                            ),
                        ),
                    ),
                )
            }
        }
    }

    fun assertSDUIBrowseMobileSimpleTextBanner(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        expectedMainText: String,
    ) {
        val viewLayout = getSDUICategoryPageViewLayout(
            retailer = retailer,
            pathIdentifier = pathIdentifier,
            isMobile = true,
        )
        val banner = viewLayout.getComponents().single { component ->
            component.loggingData?.componentName ==
                "${BROWSE_MOBILE_SIMPLE_TEXT_BANNER_RECOMMENDER.toSnakeCase()}_${pathIdentifier}_app"
        }

        assertThat(banner.loggingData!!.componentType).isEqualTo(HeaderComponent::class.jvmName)
        assertThat(banner.headerComponent).isNotNull()
        with(banner.headerComponent!!.titleElement!!.slateTextSegments.first()) {
            assertThat(content).isEqualTo(expectedMainText)
            assertThat(color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        }
        assertThat(banner.layoutElement).isNull()
    }

    fun assertFilterablePaginatedSectionIsCorrect(
        viewLayout: ViewLayout,
        navigationPath: String,
        filterKeys: List<String>,
        isApp: Boolean,
    ) {
        val filterablePaginatedSection = viewLayout.content.singleOrNull { section ->
            section.filterablePaginatedSection != null
        }
        assertThat(filterablePaginatedSection?.filterablePaginatedSection?.getSDUIFilteredComponents).isEqualTo(
            GetSDUIFilteredComponentsRequest(
                pageIdentifier = PageIdentifier(
                    categoryPage = PageIdentifier.CategoryPageIdentifier(navigationPath = navigationPath),
                ),
                filterKeys = filterKeys,
                paginationData = if (isApp) {
                    RequestPaginationData(pageNumber = 1L, pageSize = 10L)
                } else {
                    RequestPaginationData(pageNumber = 1L, pageSize = 60L)
                },
            ),
        )
        assertThat(filterablePaginatedSection?.isRequiredForInteractivity).isTrue()
        if (!isApp) {
            assertThat(filterablePaginatedSection?.filterablePaginatedSection?.getSDUINavigationTreeRequest).isEqualTo(
                GetSDUINavigationTreeRequest(navigationPath = navigationPath),
            )
        } else {
            assertThat(filterablePaginatedSection?.filterablePaginatedSection?.getSDUINavigationTreeRequest).isNull()
            assertThat(filterablePaginatedSection?.style?.responsiveHorizontalPadding).isEqualTo(
                ResponsiveSpacing(mobileAndAbove = Spacing.R),
            )
        }
    }

    fun createRecommendedBrands(hubTheme: String): List<Token<BRAND>> {
        val testBrandTokens = List(5) {
            testSetupHelper.createBrand().token
        }
        searchServiceClient.overrideCustomSearchBrands(
            hubTheme = hubTheme,
            brandTokens = testBrandTokens,
        )
        return testBrandTokens
    }

    fun createRecentlyViewedProducts(
        retailer: RetailerUserTester,
        hubTheme: String,
    ): List<Token<PRODUCT>> {
        val recentlyViewedProductTokens = createProducts(numberOfProducts = 7)
            .map { it.productToken }
            .take(5)
        for ((index, productToken) in recentlyViewedProductTokens.withIndex()) {
            testSetupHelper.createRetailerProductVisitData(
                retailerToken = retailer.token,
                productToken = productToken,
                lastPerformedAt = clock.currentDateTime().plusMinutes(index),
            )
        }
        searchServiceClient.overrideCustomSearchProducts(
            searchableProductAttributeValue = hubTheme,
            productTokens = recentlyViewedProductTokens,
        )
        return recentlyViewedProductTokens
    }

    fun createFlashSales(): List<Token<FLASH_SALE>> {
        val products = createProducts(numberOfProducts = 10)
        return products.map { product ->
            val flashSale = testSetupHelper.createFlashSale(
                brandToken = product.brandToken,
            )
            testSetupHelper.createFlashSaleItem(
                flashSaleToken = flashSale.token,
                brandToken = product.brandToken,
                productToken = product.productToken,
                productOptionToken = product.productOptionToken,
            )
            flashSale.token
        }
    }

    fun createWarehouseSale(): List<Token<FLASH_SALE>> {
        val products = createProducts(numberOfProducts = 10)
        return products.map { product ->
            val flashSale = testSetupHelper.createFlashSale(
                brandToken = product.brandToken,
                channel = FlashSale.Channel.SEASONAL_CLEARANCE,
            )
            testSetupHelper.createFlashSaleItem(
                flashSaleToken = flashSale.token,
                brandToken = product.brandToken,
                productToken = product.productToken,
                productOptionToken = product.productOptionToken,
            )
            flashSale.token
        }
    }

    private fun createProducts(
        numberOfProducts: Int,
        taxonomyType: String = "Coffee Beans",
    ): List<CreatedProduct> {
        val brandToken = testSetupHelper.createBrand().token
        return List(numberOfProducts) {
            val productToken = testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                taxonomyType = taxonomyType,
            ).token
            CreatedProduct(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = findDefaultProductOptionToken(productToken),
            )
        }
    }

    private fun findDefaultProductOptionToken(productToken: Token<PRODUCT>): Token<PRODUCT_OPTION> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductOptionTable) { productOptions ->
                addEq(productOptions.productToken, productToken)
                project(productOptions.token)
            }.maxResults(1).list().single()
        }
    }

    private fun findBrowseComponentByPlatformSuffix(
        viewLayout: ViewLayout,
        componentNamePrefix: String,
        pathIdentifier: String,
        platform: Platform,
    ): Component {
        val validNames = platformComponentSuffixes(platform).mapToSet { suffix ->
            "${componentNamePrefix}_${pathIdentifier}_$suffix"
        }
        return viewLayout.getComponents().single { component ->
            component.loggingData!!.componentName in validNames
        }
    }

    private fun platformComponentSuffixes(platform: Platform): List<String> {
        return if (platform == APP) {
            listOf("app", "mobile")
        } else {
            listOf("web")
        }
    }

    private data class CreatedProduct(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )
}
