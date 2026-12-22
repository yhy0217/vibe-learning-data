package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.homepage.MultiUserTeamUtils
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.StringTranslator
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetLayoutRecommendationSectionRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutRecommendationSurface
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.Brand
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val FIRST_ORDER_AT = DateTime(2026, 1, 15, 0, 0)

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutRecommendationSectionFetcherTest {

    private val recentlyViewedProductTokenFetcher = mockk<RecentlyViewedProductTokenFetcher>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val tileService = mockk<TileService>()
    private val multiUserTeamUtils = mockk<MultiUserTeamUtils>()
    private val stringTranslator = mockk<StringTranslator>()
    private val layoutRecommendationsHelper = mockk<LayoutRecommendationsHelper>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val currentSessionInfoProvider = mockk<ActionScopedOptional<CurrentSessionInfo>>()

    private lateinit var fetcher: LayoutRecommendationSectionFetcher

    private val ordersHost = LayoutRecommendationHostContexts.forSurface(LayoutRecommendationSurface.ORDERS)!!
    private val cartsHost = LayoutRecommendationHostContexts.forSurface(LayoutRecommendationSurface.CARTS)!!
    private val postOrderConfirmationHost =
        LayoutRecommendationHostContexts.forSurface(LayoutRecommendationSurface.POST_ORDER_CONFIRMATION)!!

    @BeforeEach
    fun setUp() {
        val mockUrlFactory = mockk<UrlFactory>()
        every {
            mockUrlFactory.productPage(
                productToken = any(),
                emailLinkName = any(),
                productOptionToken = any(),
            )
        } returns "https://faire.com/p".toHttpUrl()
        val mockBuilder = mockk<UrlFactory.Builder>()
        every {
            mockBuilder.build(
                viewOnTheWeb = any(),
                alwaysIncludeLoginToken = any(),
            )
        } returns mockUrlFactory
        every { urlFactoryBuilderProvider.get() } returns mockBuilder

        every {
            multiUserTeamUtils.shouldShowTeamInformation(retailerToken = any())
        } returns false
        every { stringTranslator.get("layout.recently_viewed.title") } returns "Recently viewed"
        every { stringTranslator.get("layout.recently_viewed.multi_users_retailer_title") } returns "Team title"
        every { stringTranslator.get("layout.ideas_for_you.title") } returns "Ideas for you"
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(requestId = "stub")
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(requestId = "stub")
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(retailerToken = any(), maxTokens = any())
        } returns listOf()
        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo(firstOrderAt = FIRST_ORDER_AT)

        fetcher = LayoutRecommendationSectionFetcher(
            recentlyViewedProductTokenFetcher = recentlyViewedProductTokenFetcher,
            searchRecommendedProductsClient = searchRecommendedProductsClient,
            tileService = tileService,
            multiUserTeamUtils = multiUserTeamUtils,
            stringTranslator = stringTranslator,
            layoutRecommendationsHelper = layoutRecommendationsHelper,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            impressionsRecorder = impressionsRecorder,
            currentSessionInfoProvider = currentSessionInfoProvider,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `getRecommendationSection orders surface returns empty layout when fewer than 3 ideas for you tokens`() {
        val retailerToken = Token.generate<RETAILER>()

        val viewLayout = fetchOrdersViewLayout(retailerToken = retailerToken)

        assertThat(viewLayout.content).isEmpty()
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.SDUI_ORDERS_PAGE)
        verify(exactly = 0) {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = any(),
                displayPage = any<ComponentDisplayPage>(),
                renderingConfig = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection orders surface shows only ideas for you and never fetches recently viewed`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val ideasProductIds = List(3) { Token.generate<PRODUCT>().id }
        arrangeIdeasForYouProducts(
            componentDisplayPage = ordersHost.componentDisplayPage,
            productIds = ideasProductIds,
            brandToken = brandToken,
        ) { response ->
            every {
                searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                    retailerToken = retailerToken.id,
                    requestId = any(),
                    maxNumResults = any(),
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.ORDERS_PAGE_IDEAS_FOR_YOU_CAROUSEL,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                )
            } returns response
        }

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = ordersHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = ordersHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )

        val viewLayout = fetchOrdersViewLayout(retailerToken = retailerToken)

        assertThat(viewLayout.content).hasSize(1)
        with(viewLayout.content.single()) {
            assertThat(loggingData!!.sectionPosition).isEqualTo(1)
            assertThat(layoutSection!!.components.single().loggingData!!.componentName)
                .isEqualTo(OnClickEventNames.ORDERS_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL)
        }
        verify(exactly = 0) {
            recentlyViewedProductTokenFetcher.getProductTokens(retailerToken = any(), maxTokens = any())
        }
    }

    @Test
    fun `getRecommendationSection orders surface returns empty layout without calling search when retailer has not placed an order`() {
        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo(firstOrderAt = null)

        val viewLayout = fetchOrdersViewLayout(retailerToken = Token.generate<RETAILER>())

        assertThat(viewLayout.content).isEmpty()
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.SDUI_ORDERS_PAGE)
        verify(exactly = 0) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                clientPageSize = any(),
                productContainerDefinition = any(),
            )
        }
        verify(exactly = 0) {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = any(),
                requestId = any(),
                componentContainerData = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection orders surface returns empty layout without calling search when session is not a retailer session`() {
        every { currentSessionInfoProvider.getIfInScope() } returns null

        val viewLayout = fetchOrdersViewLayout(retailerToken = Token.generate<RETAILER>())

        assertThat(viewLayout.content).isEmpty()
        verify(exactly = 0) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                clientPageSize = any(),
                productContainerDefinition = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection carts surface shows carousels when retailer has not placed an order`() {
        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo(firstOrderAt = null)
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )

        val viewLayout = fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content.single().layoutSection!!.components.single().loggingData!!.componentName)
            .isEqualTo(OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)
    }

    @Test
    fun `getRecommendationSection carts carousel section has expected layout section metadata`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )

        val viewLayout = fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        assertThat(viewLayout.content).hasSize(1)
        with(viewLayout.content.single()) {
            assertThat(isRequiredForInteractivity).isFalse()
            assertThat(loggingData!!.sectionPosition).isEqualTo(1)
            assertThat(layoutSection!!.layout!!.columnListLayout).isNotNull()
            assertThat(layoutSection!!.layout!!.flowLayout).isNull()
        }
    }

    @Test
    fun `getRecommendationSection carts carousel uses expected ColumnListLayout and records product impressions`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )

        val recorded = ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "req-3",
            cachedRequestId = null,
        )

        val containerDataSlot = slot<List<ComponentContainerData>>()
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = capture(containerDataSlot),
            )
        } returns recorded

        val viewLayout = fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        val section = viewLayout.content.single()
        val component = section.layoutSection!!.components.single()
        val productContainerDefinition = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(component.loggingData!!.componentName)!!
            .productContainerDefinition!!

        with(section.layoutSection!!.layout!!.columnListLayout!!) {
            assertThat(componentSpacing).isNull()
            assertThat(columnSpacing).isNull()
            assertThat(responsiveColumns).isNull()
        }

        assertThat(containerDataSlot.captured).hasSize(1)
        val containerData = containerDataSlot.captured.single() as ComponentContainerData.ProductContainerData
        assertThat(containerData.productSurfaceContainer)
            .isEqualTo(productContainerDefinition.productSurfaceContainer)
        assertThat(containerData.productContainerVariant)
            .isEqualTo(productContainerDefinition.productContainerVariant)

        with(component) {
            assertThat(loggingData!!.componentName)
                .isEqualTo(OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)
            assertThat(loggingData!!.componentType)
                .isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL.name)
            assertThat(carouselComponent!!.tiles).hasSize(3)
            assertThat(carouselComponent!!.title!!.text).isEqualTo("Recently viewed")
            assertThat(carouselComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
        }

        verify(exactly = 1) {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = fixtures.leanTiles,
                brandsByToken = fixtures.brandsByToken,
                title = "Recently viewed",
                urlFactory = any(),
            )
        }

        verify(exactly = 1) {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recorded,
                containerName = productContainerDefinition.productSurfaceContainer?.name,
                tiles = fixtures.leanTiles,
                brandsByToken = fixtures.brands,
                overridePositionsByImpressionId = mapOf(),
                productSurfaceContainer = productContainerDefinition.productSurfaceContainer,
                productContainerVariant = productContainerDefinition.productContainerVariant,
            )
        }
    }

    @Test
    fun `getRecommendationSection carts carousel uses team title when multi user team information is shown`() {
        every { multiUserTeamUtils.shouldShowTeamInformation(retailerToken = any()) } returns true

        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub-multi",
            cachedRequestId = null,
        )

        fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        verify(exactly = 1) {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = fixtures.leanTiles,
                brandsByToken = fixtures.brandsByToken,
                title = "Team title",
                urlFactory = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection carts carousel passes at most 20 recently viewed product tokens to tile service`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val thirtyProductIds = List(30) { Token.generate<PRODUCT>().id }
        val cappedTwentyIds = thirtyProductIds.take(20)
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(
                retailerToken = retailerToken,
                maxTokens = 20,
            )
        } returns cappedTwentyIds

        val leanTiles = cappedTwentyIds.map { productId ->
            LeanProductTile(
                product = LeanProduct(
                    token = productId,
                    brandToken = brandToken.id,
                ),
            )
        }
        val brands = mapOf(brandToken.id to Brand(name = "Brand", token = brandToken.id))
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = cappedTwentyIds,
                displayPage = cartsHost.componentDisplayPage,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = brands)

        val brandsByToken = brands.mapKeys { (token, _) -> token.toToken<BRAND>() }
        every {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = leanTiles,
                brandsByToken = brandsByToken,
                title = "Recently viewed",
                urlFactory = any(),
            )
        } returns LayoutRecommendationsHelper.DiscoveryCarousel(
            carouselComponent = CarouselComponent(
                tiles = leanTiles.map { lean ->
                    Tile(productTile = Tile.SduiProductTile(product = lean))
                },
                title = TextElement(
                    text = "Recently viewed",
                    style = TextElement.TextElementStyle(type = TextStyleType.PAGE_HEADER),
                ),
            ),
            settingName = null,
        )

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub-20",
            cachedRequestId = null,
        )

        val viewLayout = fetchCartsViewLayout(retailerToken = retailerToken)
        val component = viewLayout.content.single().layoutSection!!.components.single()

        assertThat(component.carouselComponent!!.tiles).hasSize(20)
        verify(exactly = 1) {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = cappedTwentyIds,
                displayPage = cartsHost.componentDisplayPage,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        }
        verify(exactly = 1) {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = leanTiles,
                brandsByToken = brandsByToken,
                title = "Recently viewed",
                urlFactory = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection carts surface shows both carousels when both have enough products`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )
        val ideasBrandToken = Token.generate<BRAND>()
        val ideasProductIds = List(3) { Token.generate<PRODUCT>().id }
        val recentlyViewedContainerDef = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)!!
            .productContainerDefinition!!
        val ideasContainerDef = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(OnClickEventNames.CART_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL)!!
            .productContainerDefinition!!
        arrangeIdeasForYouProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
            productIds = ideasProductIds,
            brandToken = ideasBrandToken,
        ) { response ->
            every {
                searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                    retailerToken = fixtures.retailerToken.id,
                    requestId = any(),
                    maxNumResults = any(),
                    productContainerDefinition = ideasContainerDef,
                )
            } returns response
        }

        val containerDataSlot = slot<List<ComponentContainerData>>()
        val recorded = ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = capture(containerDataSlot),
            )
        } returns recorded

        val viewLayout = fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        assertThat(viewLayout.content).hasSize(2)
        val componentNames = viewLayout.content.map {
            it.layoutSection!!.components.single().loggingData!!.componentName
        }
        assertThat(componentNames).containsExactly(
            OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL,
            OnClickEventNames.CART_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL,
        )

        assertThat(containerDataSlot.captured).hasSize(2)
        val (recentlyViewed, ideasForYou) = containerDataSlot.captured.map { it as ComponentContainerData.ProductContainerData }
        assertThat(recentlyViewed.productSurfaceContainer).isEqualTo(recentlyViewedContainerDef.productSurfaceContainer)
        assertThat(recentlyViewed.productContainerVariant).isEqualTo(recentlyViewedContainerDef.productContainerVariant)
        assertThat(ideasForYou.productSurfaceContainer).isEqualTo(ideasContainerDef.productSurfaceContainer)
        assertThat(ideasForYou.productContainerVariant).isEqualTo(ideasContainerDef.productContainerVariant)

        val ideasBrands = mapOf(ideasBrandToken.id to Brand(name = "Brand", token = ideasBrandToken.id))
        verify(exactly = 1) {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recorded,
                containerName = recentlyViewedContainerDef.productSurfaceContainer?.name,
                tiles = fixtures.leanTiles,
                brandsByToken = fixtures.brands,
                overridePositionsByImpressionId = mapOf(),
                productSurfaceContainer = recentlyViewedContainerDef.productSurfaceContainer,
                productContainerVariant = recentlyViewedContainerDef.productContainerVariant,
            )
        }
        verify(exactly = 1) {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recorded,
                containerName = ideasContainerDef.productSurfaceContainer?.name,
                tiles = match { it.size == 3 },
                brandsByToken = ideasBrands,
                overridePositionsByImpressionId = mapOf(),
                productSurfaceContainer = ideasContainerDef.productSurfaceContainer,
                productContainerVariant = ideasContainerDef.productContainerVariant,
            )
        }
    }

    @Test
    fun `getRecommendationSection carts surface shows only recently viewed when ideas for you has fewer than 3 products`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                retailerToken = fixtures.retailerToken.id,
                requestId = any(),
                maxNumResults = any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "stub",
            rpcProducts = List(2) { RpcProduct(token = Token.generate<PRODUCT>().id) },
        )

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = any(),
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )

        val viewLayout = fetchCartsViewLayout(retailerToken = fixtures.retailerToken)

        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content.single().layoutSection!!.components.single().loggingData!!.componentName)
            .isEqualTo(OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)
    }

    @Test
    fun `getRecommendationSection carts surface fetches ideas for you tokens via getHomeFeedRecommendationsForCarts`() {
        val retailerToken = Token.generate<RETAILER>()
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(
                retailerToken = retailerToken,
                maxTokens = 20,
            )
        } returns listOf()

        val ideasBrandToken = Token.generate<BRAND>()
        val ideasProductIds = List(3) { Token.generate<PRODUCT>().id }
        val ideasContainerDef = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.CART_PAGE_IDEAS_FOR_YOU_CAROUSEL,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        arrangeIdeasForYouProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
            productIds = ideasProductIds,
            brandToken = ideasBrandToken,
        ) { response ->
            every {
                searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                    retailerToken = retailerToken.id,
                    requestId = any(),
                    maxNumResults = any(),
                    productContainerDefinition = ideasContainerDef,
                )
            } returns response
        }

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub-carts",
            cachedRequestId = null,
        )

        val viewLayout = fetcher.getRecommendationSection(
            request = GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.CARTS,
            ),
            retailerToken = retailerToken,
        ).viewLayout!!

        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.CART_PAGE)
        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content.single().layoutSection!!.components.single().loggingData!!.componentName)
            .isEqualTo(OnClickEventNames.CART_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL)

        verify(exactly = 1) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                retailerToken = retailerToken.id,
                requestId = any(),
                maxNumResults = 20,
                productContainerDefinition = ideasContainerDef,
            )
        }
        verify(exactly = 0) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                clientPageSize = any(),
                productContainerDefinition = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection post order confirmation surface shows only recently viewed carousel`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = postOrderConfirmationHost.componentDisplayPage,
        )
        every {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForPostOrderConfirmation(
                retailerToken = fixtures.retailerToken.id,
                requestId = any(),
                maxNumResults = any(),
                productContainerDefinition = any(),
            )
        } returns ProductRecommendationResponse(
            requestId = "stub",
            rpcProducts = List(2) { RpcProduct(token = Token.generate<PRODUCT>().id) },
        )

        val recorded = ImpressionsRecorder.RecordedImpressionRequest(
            path = postOrderConfirmationHost.impressionPath,
            requestId = "stub-poc",
            cachedRequestId = null,
        )
        val containerDataSlot = slot<List<ComponentContainerData>>()
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = postOrderConfirmationHost.impressionPath,
                requestId = any(),
                componentContainerData = capture(containerDataSlot),
            )
        } returns recorded

        val viewLayout = fetcher.getRecommendationSection(
            request = GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.POST_ORDER_CONFIRMATION,
            ),
            retailerToken = fixtures.retailerToken,
        ).viewLayout!!

        assertThat(viewLayout.loggingData!!.viewDisplayPage)
            .isEqualTo(DisplayPageType.SDUI_POST_ORDER_CONFIRMATION_PAGE)
        assertThat(viewLayout.content).hasSize(1)
        with(viewLayout.content.single()) {
            assertThat(loggingData!!.sectionPosition).isEqualTo(1)
            assertThat(layoutSection!!.components.single().loggingData!!.componentName)
                .isEqualTo(OnClickEventNames.POST_ORDER_CONFIRMATION_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)
        }

        val recentlyViewedContainerDef = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(OnClickEventNames.POST_ORDER_CONFIRMATION_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)!!
            .productContainerDefinition!!
        assertThat(containerDataSlot.captured).hasSize(1)
        val containerData = containerDataSlot.captured.single() as ComponentContainerData.ProductContainerData
        assertThat(containerData.productSurfaceContainer)
            .isEqualTo(recentlyViewedContainerDef.productSurfaceContainer)

        verify(exactly = 1) {
            impressionsRecorder.recordProductTiles(
                recordedImpressionRequest = recorded,
                containerName = recentlyViewedContainerDef.productSurfaceContainer?.name,
                tiles = fixtures.leanTiles,
                brandsByToken = fixtures.brands,
                overridePositionsByImpressionId = mapOf(),
                productSurfaceContainer = recentlyViewedContainerDef.productSurfaceContainer,
                productContainerVariant = recentlyViewedContainerDef.productContainerVariant,
            )
        }
    }

    @Test
    fun `getRecommendationSection post order confirmation surface fetches ideas for you tokens via getHomeFeedRecommendationsForPostOrderConfirmation`() {
        val retailerToken = Token.generate<RETAILER>()
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(
                retailerToken = retailerToken,
                maxTokens = 20,
            )
        } returns listOf()

        val ideasBrandToken = Token.generate<BRAND>()
        val ideasProductIds = List(3) { Token.generate<PRODUCT>().id }
        val ideasContainerDef = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.POST_ORDER_CONFIRMATION_PAGE_IDEAS_FOR_YOU_CAROUSEL,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        arrangeIdeasForYouProducts(
            componentDisplayPage = postOrderConfirmationHost.componentDisplayPage,
            productIds = ideasProductIds,
            brandToken = ideasBrandToken,
        ) { response ->
            every {
                searchRecommendedProductsClient.getHomeFeedRecommendationsForPostOrderConfirmation(
                    retailerToken = retailerToken.id,
                    requestId = any(),
                    maxNumResults = any(),
                    productContainerDefinition = ideasContainerDef,
                )
            } returns response
        }

        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = postOrderConfirmationHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = postOrderConfirmationHost.impressionPath,
            requestId = "stub-poc-ideas",
            cachedRequestId = null,
        )

        val viewLayout = fetcher.getRecommendationSection(
            request = GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.POST_ORDER_CONFIRMATION,
            ),
            retailerToken = retailerToken,
        ).viewLayout!!

        assertThat(viewLayout.loggingData!!.viewDisplayPage)
            .isEqualTo(DisplayPageType.SDUI_POST_ORDER_CONFIRMATION_PAGE)
        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content.single().layoutSection!!.components.single().loggingData!!.componentName)
            .isEqualTo(OnClickEventNames.POST_ORDER_CONFIRMATION_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL)

        verify(exactly = 1) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForPostOrderConfirmation(
                retailerToken = retailerToken.id,
                requestId = any(),
                maxNumResults = 20,
                productContainerDefinition = ideasContainerDef,
            )
        }
        verify(exactly = 0) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForOrdersPage(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                clientPageSize = any(),
                productContainerDefinition = any(),
            )
        }
        verify(exactly = 0) {
            searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                retailerToken = any(),
                requestId = any(),
                maxNumResults = any(),
                productContainerDefinition = any(),
            )
        }
    }

    @Test
    fun `getRecommendationSection assigns the discovery carousel setting on view for both carousels`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
            settingName = SDUI_SLATE_CAROUSEL_261006.name,
        )
        arrangeIdeasForYouProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
            productIds = List(3) { Token.generate<PRODUCT>().id },
            brandToken = Token.generate<BRAND>(),
            settingName = SDUI_SLATE_CAROUSEL_261006.name,
        ) { response ->
            every {
                searchRecommendedProductsClient.getHomeFeedRecommendationsForCarts(
                    retailerToken = fixtures.retailerToken.id,
                    requestId = any(),
                    maxNumResults = any(),
                    productContainerDefinition = any(),
                )
            } returns response
        }
        stubCartsImpressionRequest()

        val components = fetchCartsViewLayout(retailerToken = fixtures.retailerToken).content
            .map { it.layoutSection!!.components.single() }

        assertThat(components).hasSize(2)
        for (component in components) {
            assertThat(component.onView.map { it.assignSetting?.settingName })
                .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
        }
    }

    @Test
    fun `getRecommendationSection leaves onView empty when the discovery carousel has no setting name`() {
        val fixtures = arrangeRecentlyViewedCarouselWithThreeProducts(
            componentDisplayPage = cartsHost.componentDisplayPage,
        )
        stubCartsImpressionRequest()

        val component = fetchCartsViewLayout(retailerToken = fixtures.retailerToken).content
            .single().layoutSection!!.components.single()

        assertThat(component.onView).isEmpty()
    }

    private fun stubCartsImpressionRequest() {
        every {
            impressionsRecorder.storeImpressionRequest(
                request = any<GetLayoutRecommendationSectionRequest>(),
                path = cartsHost.impressionPath,
                requestId = any(),
                componentContainerData = any(),
            )
        } returns ImpressionsRecorder.RecordedImpressionRequest(
            path = cartsHost.impressionPath,
            requestId = "stub",
            cachedRequestId = null,
        )
    }

    private fun arrangeRecentlyViewedCarouselWithThreeProducts(
        componentDisplayPage: ComponentDisplayPage,
        settingName: String? = null,
    ): RecentlyViewedCarouselFixtures {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val productIds = List(3) { Token.generate<PRODUCT>().id }
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(
                retailerToken = retailerToken,
                maxTokens = 20,
            )
        } returns productIds

        val leanTiles = productIds.map { productId ->
            LeanProductTile(
                product = LeanProduct(
                    token = productId,
                    brandToken = brandToken.id,
                ),
            )
        }
        val brands = mapOf(brandToken.id to Brand(name = "Brand", token = brandToken.id))
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productIds,
                displayPage = componentDisplayPage,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = brands)

        val brandsByToken = brands.mapKeys { (token, _) -> token.toToken<BRAND>() }
        every {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = leanTiles,
                brandsByToken = brandsByToken,
                title = any(),
                urlFactory = any(),
            )
        } answers {
            val carouselTitle = arg<String>(2)
            LayoutRecommendationsHelper.DiscoveryCarousel(
                carouselComponent = CarouselComponent(
                    tiles = leanTiles.map { lean ->
                        Tile(productTile = Tile.SduiProductTile(product = lean))
                    },
                    title = TextElement(
                        text = carouselTitle,
                        style = TextElement.TextElementStyle(type = TextStyleType.PAGE_HEADER),
                    ),
                ),
                settingName = settingName,
            )
        }

        return RecentlyViewedCarouselFixtures(
            retailerToken = retailerToken,
            leanTiles = leanTiles,
            brands = brands,
            brandsByToken = brandsByToken,
        )
    }

    private fun arrangeIdeasForYouProducts(
        componentDisplayPage: ComponentDisplayPage,
        productIds: List<String>,
        brandToken: Token<BRAND>,
        settingName: String? = null,
        stubRpc: (ProductRecommendationResponse) -> Unit,
    ) {
        stubRpc(
            ProductRecommendationResponse(
                requestId = "stub",
                rpcProducts = productIds.map { RpcProduct(token = it) },
            ),
        )

        val leanTiles = productIds.map { productId ->
            LeanProductTile(product = LeanProduct(token = productId, brandToken = brandToken.id))
        }
        val brands = mapOf(brandToken.id to Brand(name = "Brand", token = brandToken.id))
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = productIds,
                displayPage = componentDisplayPage,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = brands)

        every {
            layoutRecommendationsHelper.buildDiscoveryCarousel(
                leanProductTiles = leanTiles,
                brandsByToken = brands.mapKeys { (token, _) -> token.toToken<BRAND>() },
                title = "Ideas for you",
                urlFactory = any(),
            )
        } answers {
            LayoutRecommendationsHelper.DiscoveryCarousel(
                carouselComponent = CarouselComponent(
                    tiles = leanTiles.map { lean -> Tile(productTile = Tile.SduiProductTile(product = lean)) },
                    title = TextElement(
                        text = "Ideas for you",
                        style = TextElement.TextElementStyle(type = TextStyleType.PAGE_HEADER),
                    ),
                ),
                settingName = settingName,
            )
        }
    }

    private data class RecentlyViewedCarouselFixtures(
        val retailerToken: Token<RETAILER>,
        val leanTiles: List<LeanProductTile>,
        val brands: Map<String, Brand>,
        val brandsByToken: Map<Token<BRAND>, Brand>,
    )

    private fun fetchOrdersViewLayout(retailerToken: Token<RETAILER>): ViewLayout {
        return fetchViewLayout(surface = LayoutRecommendationSurface.ORDERS, retailerToken = retailerToken)
    }

    private fun fetchCartsViewLayout(retailerToken: Token<RETAILER>): ViewLayout {
        return fetchViewLayout(surface = LayoutRecommendationSurface.CARTS, retailerToken = retailerToken)
    }

    private fun fetchViewLayout(
        surface: LayoutRecommendationSurface,
        retailerToken: Token<RETAILER>,
    ): ViewLayout {
        return fetcher.getRecommendationSection(
            request = GetLayoutRecommendationSectionRequest(recommendationSurface = surface),
            retailerToken = retailerToken,
        ).viewLayout!!
    }

    private fun retailerSessionInfo(firstOrderAt: DateTime?): RetailerSessionInfo {
        return mockk {
            every { this@mockk.firstOrderAt } returns firstOrderAt
        }
    }
}
