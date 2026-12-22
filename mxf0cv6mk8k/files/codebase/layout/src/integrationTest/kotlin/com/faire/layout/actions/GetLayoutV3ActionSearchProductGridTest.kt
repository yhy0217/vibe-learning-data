package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.brand.updateShopPreferences
import com.faire.core.logging.TagProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.OrderedComponents.Companion.componentWidth
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponent
import com.faire.layout.getComponents
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.unwrapComponent
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.badges.Badge
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle.CarouselTransitionStyle.DEFAULT_CAROUSEL_TRANSITION_STYLE
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import com.faire.proto.products.PromotedType
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.SettingsMutator
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val POST_SLOTTING_CANDIDATE_SET_ID = "kq5u8hpqx3tc4fmjdgbn"

@MiskTest(startService = true)
@TagProductArea(com.faire.core.logging.proto.ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchProductGridTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, false)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, false)
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `search page flow layout pagination with product tiles`() {
        settingsMutator.writeSingleValue(ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925, true)
        val brand = testSetupHelper.createBrand()
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(4) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )

        // page 1
        val pageOneResponse = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        // pagination
        with(pageOneResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(6L)
            assertThat(totalResults).isEqualTo(7L)
            assertThat(pageCount).isEqualTo(2L)
        }

        // components
        val orderedComponents = pageOneResponse.layoutComponents!!.getComponentsInRenderedOrder()
        orderedComponents.assertComponentCount(
            mobile = 8,
            tablet = 8,
            desktop = 10,
            xLarge = 10,
        )

        // top horizontal line component
        with(orderedComponents.desktopAndAbove.getComponent<DividerComponent>(4)) {
            assertThat(loggingData!!.componentName).isEqualTo("search_horizontal_line_top_relevance_carousel_web")
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.responsiveTopSpacing)
                .isEqualTo(ResponsiveSpacing(desktopAndAbove = Spacing.XL, mobileAndAbove = Spacing.R))
            assertThat(style!!.responsiveBottomSpacing)
                .isEqualTo(ResponsiveSpacing(desktopAndAbove = Spacing.L, mobileAndAbove = Spacing.R))
            assertThat(dividerComponent).isNotNull()
            assertThat(viewports).containsExactly(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }

        // irrelevant product carousel component
        val irrelevantProductCarouselComponent = orderedComponents.desktopAndAbove.getComponent<CarouselComponent>(5)
        with(irrelevantProductCarouselComponent.loggingData!!) {
            assertThat(componentName).isEqualTo(ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name)
            assertThat(componentType).isEqualTo("PRODUCT_TILE_CAROUSEL")
            assertThat(requestId).isNotNull()
        }
        with(irrelevantProductCarouselComponent.carouselComponent!!.logImpressionEvent!!) {
            assertThat(eventName).isEqualTo("search-carousel-action_category_impression")
            assertThat(parameters).containsExactly(
                irrelevantProductCarouselComponent.loggingData!!.requestId,
                ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name,
            )
            assertThat(postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
            assertThat(rowStartIndex!!.desktopAndAbove).isEqualTo(2)
            assertThat(primaryGridViewPortWidth!!.desktopAndAbove).isEqualTo(2)
            assertThat(carouselViewPortWidth!!.desktopAndAbove).isEqualTo(4)
            assertThat(carouselAbsoluteStartIndex!!.desktopAndAbove).isEqualTo(5)
        }
        with(irrelevantProductCarouselComponent.style!!) {
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(responsiveHorizontalSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(responsiveHorizontalSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveTopSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveBottomSpacing!!.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveBottomSpacing!!.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
        assertThat(irrelevantProductCarouselComponent.isRequiredForInteractivity).isFalse()
        with(irrelevantProductCarouselComponent.carouselComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(title!!.text).isEqualTo("Explore beyond your search")
            val carouselStyle = style!!
            assertThat(carouselStyle.transitionStyle).isEqualTo(DEFAULT_CAROUSEL_TRANSITION_STYLE)
            assertThat(carouselStyle.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
            assertThat(carouselStyle.loopBehavior).isEqualTo(LoopBehavior.NO_LOOP)
            assertThat(carouselStyle.backgroundColor).isEqualTo(ColorTokenKey.CORE_BACKGROUND_PRIMARY)
            assertThat(carouselStyle.tileSpacing).isEqualTo(Spacing.R)
            assertThat(carouselStyle.tileWidth!!.fractional!!.responsiveTilesPerSlide!!.mobileAndAbove).isEqualTo(2.1f)
            assertThat(carouselStyle.tileWidth!!.fractional!!.responsiveTilesPerSlide!!.tabletAndAbove).isEqualTo(5.1f)
            assertThat(carouselStyle.tileWidth!!.fractional!!.responsiveTilesPerSlide!!.desktopAndAbove).isEqualTo(6f)
            assertThat(carouselStyle.tileWidth!!.fractional!!.responsiveTilesPerSlide!!.xLargeAndAbove).isEqualTo(8f)
            val productTiles = tiles.map { it.productTile!! }
            assertThat(
                productTiles.map { productTile ->
                    productTile.product!!.product!!.token to productTile.product!!.product!!.name
                },
            ).containsExactlyElementsOf(irrelevantProducts.map { it.token.id to it.name })
            assertThat(
                productTiles.map { productTile ->
                    productTile.brandInfo!!.token to productTile.brandInfo!!.name
                },
            ).containsExactlyElementsOf(List(4) { brand.token.id to brand.name })
        }

        // bottom horizontal line component
        with(orderedComponents.desktopAndAbove.getComponent<DividerComponent>(6)) {
            assertThat(loggingData!!.componentName).isEqualTo("search_horizontal_line_bottom_relevance_carousel_web")
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.responsiveTopSpacing)
                .isEqualTo(ResponsiveSpacing(desktopAndAbove = Spacing.L, mobileAndAbove = Spacing.R))
            assertThat(style!!.responsiveBottomSpacing)
                .isEqualTo(ResponsiveSpacing(desktopAndAbove = Spacing.XL, mobileAndAbove = Spacing.R))
            assertThat(dividerComponent).isNotNull()
            assertThat(viewports).containsExactly(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }

        // product grid title
        with(orderedComponents.desktopAndAbove.getComponent<HeaderComponent>(7)) {
            assertThat(loggingData!!.componentName).isEqualTo(SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT)
            assertThat(style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(headerComponent!!.title!!.text).isEqualTo("More results for \"test\"")
        }

        // product tiles
        val productTileComponents = orderedComponents.desktopAndAbove.getComponents<TileWrapperComponent>()
        assertThat(productTileComponents).allSatisfy { tile ->
            assertThat(tile.loggingData!!.componentName).isEqualTo("SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS")
            assertThat(tile.loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
            assertThat(tile.loggingData!!.requestId).isNotEmpty()
            assertThat(tile.onView[0].logEvent!!.eventName).isEqualTo("search-product_batch-view")
            assertThat(tile.onView[0].logEvent!!.parameters).hasSize(2)
        }

        // Click events are only configured for mobile clients
        assertThat(productTileComponents).allSatisfy { tile ->
            assertThat(tile.tileWrapperComponent!!.tile!!.onClick).isEmpty()
        }

        assertThat(productTileComponents.take(3)).allSatisfy { tile ->
            assertThat(tile.isRequiredForInteractivity).isTrue()
        }
        assertThat(productTileComponents.takeLast(3)).allSatisfy { tile ->
            assertThat(tile.isRequiredForInteractivity).isFalse()
        }

        val productWithBrandTiles = productTileComponents
            .map { it.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!! }
        with(productWithBrandTiles) {
            assertThat(
                map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.product!!.product!!.token to productWithBrandInfoTile.product!!.product!!.name
                },
            ).containsExactlyElementsOf(products.take(6).map { it.token.id to it.name })
            assertThat(
                map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.brand!!.token to productWithBrandInfoTile.brand!!.name
                },
            ).containsExactlyElementsOf(List(6) { brand.token.id to brand.name })
        }

        // layout
        val desktopAndXLargeLayout = listOf(
            componentWidth<TileWrapperComponent>(50F),
            componentWidth<TileWrapperComponent>(50F),
            componentWidth<TileWrapperComponent>(50F),
            componentWidth<TileWrapperComponent>(50F),
            componentWidth<DividerComponent>(100F),
            componentWidth<CarouselComponent>(100F),
            componentWidth<DividerComponent>(100F),
            componentWidth<HeaderComponent>(100F),
            componentWidth<TileWrapperComponent>(50F),
            componentWidth<TileWrapperComponent>(50F),
        )

        orderedComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<TileWrapperComponent>(100F),
                componentWidth<TileWrapperComponent>(100F),
                componentWidth<CarouselComponent>(100F),
                componentWidth<HeaderComponent>(100F),
                componentWidth<TileWrapperComponent>(100F),
                componentWidth<TileWrapperComponent>(100F),
                componentWidth<TileWrapperComponent>(100F),
                componentWidth<TileWrapperComponent>(100F),
            ),
            tablet = listOf(
                componentWidth<TileWrapperComponent>(50F),
                componentWidth<TileWrapperComponent>(50F),
                componentWidth<TileWrapperComponent>(50F),
                componentWidth<TileWrapperComponent>(50F),
                componentWidth<CarouselComponent>(100F),
                componentWidth<HeaderComponent>(100F),
                componentWidth<TileWrapperComponent>(50F),
                componentWidth<TileWrapperComponent>(50F),
            ),
            desktop = desktopAndXLargeLayout,
            xLarge = desktopAndXLargeLayout,
        )

        with(pageOneResponse.layoutComponents!!.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)
            assertThat(rowSpacing!!.tabletAndAbove).isNull()
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
        }

        // page 2
        val pageTwoResponse = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 2L,
        )

        with(pageTwoResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(6L)
            assertThat(totalResults).isEqualTo(7L)
            assertThat(pageCount).isEqualTo(2L)
        }

        val pageTwoOrderedComponents = pageTwoResponse.layoutComponents!!.getComponentsInRenderedOrder()
        pageTwoOrderedComponents.assertComponentCount(
            mobile = 1,
            tablet = 1,
            desktop = 1,
            xLarge = 1,
        )

        val pageTwoProductTileComponent = pageTwoOrderedComponents.getAndAssertComponent<TileWrapperComponent>(0)
        assertThat(pageTwoProductTileComponent.isRequiredForInteractivity).isTrue()

        with(pageTwoProductTileComponent.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!!.product!!.product!!) {
            assertThat(token).isEqualTo(products.last().token.id)
            assertThat(name).isEqualTo(products.last().name)
        }
        with(pageTwoProductTileComponent.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!!.brand!!) {
            assertThat(token).isEqualTo(brand.token.id)
            assertThat(name).isEqualTo(brand.name)
        }

        pageTwoOrderedComponents.assertComponentWidths(
            mobile = listOf(componentWidth<TileWrapperComponent>(100F)),
            tablet = listOf(componentWidth<TileWrapperComponent>(50F)),
            desktop = listOf(componentWidth<TileWrapperComponent>(50F)),
            xLarge = listOf(componentWidth<TileWrapperComponent>(50F)),
        )

        with(pageTwoResponse.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(mobileAndAbove).isEqualTo(Spacing.XS)
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page shows ADs`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            productPromotedBy = listOf(
                listOf(Product.PromotedType.ADS),
                listOf(),
                listOf(Product.PromotedType.ADS),
            ),
        )

        assertThat(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
                .layoutComponents!!
                .getComponentsInRenderedOrder()
                .desktopAndAbove
                .takeLast(3)
                .map { component ->
                    val product = component.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!!.product!!.product!!
                    product.token to product.promotedBy
                },
        ).containsExactlyElementsOf(
            listOf(
                products[0].token.id to listOf(PromotedType.ADS),
                products[1].token.id to listOf(),
                products[2].token.id to listOf(PromotedType.ADS),
            ),
        )
        assertNoErrorMetrics()
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `search product endpoint returns metadata and showFilters`(containsFilterKeys: Boolean) {
        val filterKeys = if (containsFilterKeys) listOf("test") else listOf()

        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = filterKeys,
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = filterKeys,
                pageNumber = 1L,
            ),
        ) {
            assertThat(showFilters).isTrue()

            val orderedComponents = layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
            assertThat(
                orderedComponents
                    .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token },
            ).containsExactlyElementsOf(products.map { it.token.id })

            assertThat(
                orderedComponents.unwrapComponent<CarouselComponent>(4).tiles
                    .map { it.productTile!!.product!!.product!!.token },
            ).containsExactlyElementsOf(irrelevantProducts.map { it.token.id })

            assertThat(productTokens).containsExactlyElementsOf((products + irrelevantProducts).map { it.token.id })
            assertThat(requestId).isNotNull()
        }

        with(
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = filterKeys,
                pageNumber = 2L,
            ),
        ) {
            assertThat(showFilters).isEqualTo(containsFilterKeys)
            assertThat(layoutComponents!!.components.single().loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
            assertThat(productTokens).isEmpty()
            assertThat(requestId).isNull()
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search product endpoint does not return brand catalog info`() {
        val brand1 = testSetupHelper.createBrand(name = "test 1", initialProductCount = 0)
        val productsFromBrand1 = List(3) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }

        val brand2 = testSetupHelper.createBrand(name = "test 2", initialProductCount = 0)
        val productsFromBrand2 = List(2) { testSetupHelper.createProductForBrand(brandToken = brand2.token) }

        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand2.token) }

        val brand3 = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProduct = testSetupHelper.createProductForBrand(brandToken = brand3.token)

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = (productsFromBrand1 + productsFromBrand2).map { it.token },
            productImpressionIds = (productsFromBrand1 + productsFromBrand2)
                .map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            suggestedBrandToken = brand3.token,
            brandSearchProducts = listOf(
                TestQueryProduct(
                    token = brandSearchProduct.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val orderedAboveFilterBarComponents = response.aboveFilterBarLayoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
        with(orderedAboveFilterBarComponents.unwrapComponent<TileWrapperComponent>(1).tile!!.productTile!!) {
            assertThat(product!!.product!!.token).isEqualTo(brandSearchProduct.token.id)
            assertThat(brandInfo!!.catalogSize).isNull()
        }

        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder().desktopAndAbove
        with(orderedComponents) {
            assertThat(
                this.unwrapComponent<CarouselComponent>(5).tiles
                    .map { tile ->
                        val productTile = tile.productTile!!
                        productTile.product!!.product!!.token to productTile.brandInfo!!.catalogSize
                    },
            ).containsExactlyInAnyOrder(
                Pair(irrelevantProducts[0].token.id, null),
                Pair(irrelevantProducts[1].token.id, null),
            )

            assertThat(
                this.getComponents<TileWrapperComponent>().map { component ->
                    val productWithBrandInfoTile = component.tileWrapperComponent?.tile?.productWithBrandInfoTile!!
                    productWithBrandInfoTile.product!!.product!!.token to productWithBrandInfoTile.brand!!.catalogSize
                },
            ).containsExactlyInAnyOrder(
                productsFromBrand1[0].token.id to null,
                productsFromBrand1[1].token.id to null,
                productsFromBrand1[2].token.id to null,
                productsFromBrand2[0].token.id to null,
                productsFromBrand2[1].token.id to null,
            )
        }
        assertNoErrorMetrics()
    }

    @Test
    fun `search page shows VOLUME_PRICING badge for products with volume pricing`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }

        assertThat(productTiles).hasSize(1)

        with(productTiles.single()) {
            assertThat(this.product!!.product!!.token).isEqualTo(product.token.id)

            val badges = this.product!!.badgeList?.badges ?: listOf()
            val volumePricingBadge = badges.firstOrNull { it.type == Badge.BadgeType.VOLUME_PRICING }

            assertThat(volumePricingBadge).isNotNull()
            assertThat(volumePricingBadge!!.displayToUser).isTrue()
            assertThat(volumePricingBadge.style?.badgeMessage).isEqualTo("3%")
        }
    }

    @Test
    fun `search page does not show VOLUME_PRICING badge for products with volume pricing if disabled`() {
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021, true)
        settingsMutator.writeSingleValue(CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_ASYNC_251030, true)
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createRetailerBrandVolumeBasedDiscountStatus(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            year = clock.currentDateTime().year,
            tier = VolumeBasedDiscountTierEnum.BRONZE,
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val productTiles = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }

        assertThat(productTiles).hasSize(1)

        with(productTiles.single()) {
            assertThat(this.product!!.product!!.token).isEqualTo(product.token.id)

            val badges = this.product!!.badgeList?.badges ?: listOf()
            assertThat(badges).noneMatch { it.type == Badge.BadgeType.VOLUME_PRICING }
        }
    }
    @Test
    fun `search page tile details excludes out of stock options`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.serviceEventFixture.updateShopPreferences(
            brand.token,
            hidePreorderableProducts = false,
        )

        val shipDate = clock.currentDateTime().plusDays(30)
        val differentShipDate = clock.currentDateTime().plusDays(60)

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = shipDate,
            createProductOption = false,
        )

        val blueSwatchImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)
        val greenSwatchImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)
        val redSwatchImage = testSetupHelper.createImage(type = Image.Type.PRODUCT_OPTION)

        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = SimpleProductVariationMapEntry.COLOR_VARIATION_NAME,
                    values = listOf("Blue", "Green", "Red"),
                    valueImages = listOf(blueSwatchImage, greenSwatchImage, redSwatchImage),
                ),
            ),
        )

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Blue",
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = shipDate,
            expectedShipWindowDays = 30,
            variations = mapOf(SimpleProductVariationMapEntry.COLOR_VARIATION_NAME to "Blue"),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Green",
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = shipDate,
            expectedShipWindowDays = 30,
            variations = mapOf(SimpleProductVariationMapEntry.COLOR_VARIATION_NAME to "Green"),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Red",
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = differentShipDate,
            expectedShipWindowDays = 30,
            state = Product.State.SALES_PAUSED,
            variations = mapOf(SimpleProductVariationMapEntry.COLOR_VARIATION_NAME to "Red"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1,
        )

        val productTile = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }
            .single()

        assertThat(productTile.product?.availabilityInfo).isEqualTo("Preorder")

        val swatchDetails = productTile.product?.optionsDetails?.swatchDetails
        assertThat(swatchDetails?.swatchPreviewImages).hasSize(2)
        assertThat(swatchDetails?.swatchesAndOptions).hasSize(2)
    }

    @Test
    fun `product with all OOS options and allowSalesWhenOutOfStock true is returned`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            allowSalesWhenOutOfStock = true,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(impressionsRecorder.generateImpressionId()),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            pageNumber = 1L,
        )

        val productTile = response.mainGridProductComponents().single()
        assertThat(productTile.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token)
            .isEqualTo(product.token.id)
    }

    @Test
    fun `product grid interactivity disabled when brand search present on web`() {
        val mainBrand = testSetupHelper.createBrand()
        val mainProducts = List(6) { testSetupHelper.createProductForBrand(brandToken = mainBrand.token) }

        val suggestedBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = suggestedBrand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { impressionsRecorder.generateImpressionId() },
            suggestedBrandToken = suggestedBrand.token,
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(
                    token = productEvent.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        assertThat(response.mainGridProductComponents()).allMatch { component -> component.isRequiredForInteractivity == false }
    }

    @Test
    fun `product grid interactivity disabled when brand search present on mobile`() {
        val mainBrand = testSetupHelper.createBrand()
        val mainProducts = List(6) { testSetupHelper.createProductForBrand(brandToken = mainBrand.token) }

        val suggestedBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = suggestedBrand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = mainProducts.map { it.token },
            productImpressionIds = mainProducts.map { impressionsRecorder.generateImpressionId() },
            suggestedBrandToken = suggestedBrand.token,
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(
                    token = productEvent.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        assertThat(response.mainGridProductComponents()).allMatch { component -> component.isRequiredForInteractivity == false }
    }

    private fun testQueryProduct(
        token: com.faire.common.Token<com.faire.common.TokenType.PRODUCT>,
        impressionId: String = impressionsRecorder.generateImpressionId(),
        promotedBy: List<Product.PromotedType>? = listOf(),
    ): TestQueryProduct {
        return TestQueryProduct(token, impressionId, promotedBy)
    }
}
