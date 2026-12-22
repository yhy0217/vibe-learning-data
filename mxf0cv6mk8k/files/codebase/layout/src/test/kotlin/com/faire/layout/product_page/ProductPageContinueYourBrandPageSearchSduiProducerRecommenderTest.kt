package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_ENABLED
import com.faire.layout.LayoutProductDetailPageSettings.PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH
import com.faire.layout.LayoutServiceSetting.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027
import com.faire.layout.OnClickEventNames.PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.SearchCoreSettings.BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val QUERY = "candles"
private const val REQUEST_ID = "pdp-request-id"
private const val TITLE = "Continue your search for “candles”"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private const val CURRENT_ORIGIN = "https://retailer.example"

@TagProductArea(ProductArea.BRAND_PAGE_SEARCH)
internal class ProductPageContinueYourBrandPageSearchSduiProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val searchBrandProductsClient = mockk<SearchBrandProductsClient>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private val stringTranslator = mockk<StringTranslator>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val navigationResolver = mockk<SDUINavigationLinkResolver>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val carouselSessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns FakeLoggedOutSessionData
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val currentProductToken = Token.generate<PRODUCT>()
    private val resultTokens = List(8) { Token.generate<PRODUCT>() }
    private val searchCalls = mutableListOf<SearchCall>()
    private var carouselSettingReads = 0

    init {
        stubCarouselSetting(enabled = true)
        every { settings.get(any<RetailerSessionData>(), BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124) } returns true
        stubSearchResults(resultTokens)
        every { settings.get(any<RetailerSessionData>(), PDP_CAROUSEL_TILE_PARITY_XP_261022) } returns false
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns false
        every { settings.get(PDP_CONTINUE_YOUR_SEARCH_ENABLED) } returns true
        every { settings.get(PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH) } returns 40
        every { stringTranslator.get("layout.product.continue_your_search.back_to_my_search") } returns "Back to my search"
        every { stringTranslator.get("layout.product.continue_your_search.shop_all_results") } returns "Shop all results"
        every { stringTranslator.get("layout.product.continue_your_search.title", any()) } answers {
            "Continue your search for “${secondArg<Map<String, String>>().getValue("query")}”"
        }
        every { requestInformationProvider.getIfInScope() } returns null
        val urlFactory = mockk<UrlFactory>()
        every { urlFactoryBuilderProvider.get().build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(brandToken) } returns "https://www.faire.com/brand/${brandToken.id}".toHttpUrl()
        every { urlFactory.productPage(any(), any(), any()) } answers {
            "https://www.faire.com/product/${firstArg<Token<PRODUCT>>().id}".toHttpUrl()
        }
        every { urlFactory.tryParseAbsoluteUrl(any()) } answers { firstArg<String>().toHttpUrl() }
        every { navigationResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().getRelative() }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
    }

    private val recommender = ProductPageContinueYourBrandPageSearchSduiProducerRecommender(
        settings = settings,
        searchBrandProductsClient = searchBrandProductsClient,
        shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        sduiNavigationLinkResolver = navigationResolver,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            settings = settings,
            sessionDataProvider = carouselSessionDataProvider,
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = navigationResolver,
            ),
        ),
        carouselCtaButtonResolver = RecommenderCarouselCtaButtonResolver(
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = navigationResolver,
        ),
        carouselTileParityResolver = ProductPageCarouselTileParityResolver(settings),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    @Test
    fun `produces nothing without a search context`() {
        assertThat(recommender.produces(newContext(searchContext = null))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing for a search context without a query`() {
        assertThat(recommender.produces(newContext(searchContext = BrandPageSearchContext(query = null)))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing for a non SDUI request`() {
        assertThat(recommender.produces(newContext(isSDUI = false))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing for a logged out visitor`() {
        assertThat(recommender.produces(newContext(retailerToken = null))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing without a product`() {
        assertThat(recommender.produces(newContext(productToken = null))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing without a brand`() {
        assertThat(recommender.produces(newContext(brand = null))).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces nothing and neither reads the experiment nor searches when the kill switch is off`() {
        every { settings.get(PDP_CONTINUE_YOUR_SEARCH_ENABLED) } returns false

        assertThat(recommender.produces(newContext())).isNull()
        assertIneligibleRequestSkipsSettingAndSearch()
    }

    @Test
    fun `produces data hidden for the experiment with the same search results when the setting is off`() {
        stubCarouselSetting(enabled = false)

        val data = recommender.produces(newContext()) as ProductPageContinueYourBrandPageSearchSduiData

        with(data) {
            assertThat(isHiddenForExperiment).isTrue()
            assertThat(type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
            assertThat(recoveryKeys.map { it.token }).containsExactlyElementsOf(resultTokens)
        }
        assertThat(carouselSettingReads).isEqualTo(1)
        assertThat(searchCalls).hasSize(1)
    }

    @ParameterizedTest
    @CsvSource("false,false", "false,true", "true,false", "true,true")
    fun `typeahead visibility depends only on its own experiment`(typeaheadEnabled: Boolean, cysEnabled: Boolean) {
        stubCarouselSetting(enabled = cysEnabled)
        every {
            settings.get(any<RetailerSessionData>(), BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124)
        } returns typeaheadEnabled

        val data = recommender.produces(
            newContext(searchContext = brandPageSearchContext().copy(origin = BrandPageSearchContext.Origin.SUGGESTIONS)),
        ) as ProductPageContinueYourBrandPageSearchSduiData

        assertThat(data.isHiddenForExperiment).isEqualTo(!typeaheadEnabled)
        assertThat(carouselSettingReads).isEqualTo(0)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(resultTokens)
    }

    @Test
    fun `produces nothing in either arm when the brand search fails`() {
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.PDP_CONTINUE_BRAND_PAGE_SEARCH,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
            )
        } throws IllegalStateException("search unavailable")

        assertThat(recommender.produces(newContext())).isNull()
        stubCarouselSetting(enabled = false)
        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `produces nothing in either arm with fewer than five results`() {
        stubCarouselSetting(enabled = false)
        stubSearchResults(resultTokens.take(4))

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `reruns the brand page search for the product's own brand`() {
        val context = newContext(
            searchContext = brandPageSearchContext().copy(
                filterKeys = listOf("category:Home Decor"),
            ),
        )

        recommender.produces(context)

        assertThat(searchCalls.single()).isEqualTo(
            SearchCall(
                brandToken = brandToken,
                retailerToken = retailerToken,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 60L),
                query = QUERY,
                category = null,
                requestId = REQUEST_ID,
                filterKeys = listOf("category:Home Decor"),
                includeSalesPaused = true,
                rankingBoost = SearchMakerProductsRequest.RankingBoost(),
                returnRetrievalAndRankingDebugInfo = false,
                referrer = SearchRequestReferrer(
                    referrerType = SearchRequestReferrerType.PRODUCT_PAGE_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL,
                ),
                returnSettingsToAssignOnGridView = false,
            ),
        )
    }

    @Test
    fun `produces the search results in order without the current product`() {
        stubSearchResults(listOf(resultTokens[0], currentProductToken) + resultTokens.drop(1))

        val data = recommender.produces(newContext()) as ProductPageContinueYourBrandPageSearchSduiData

        with(data) {
            assertThat(recommenderClassName).isEqualTo("ProductPageContinueYourBrandPageSearchSduiProducerRecommender")
            assertThat(recoveryKeys).containsExactlyElementsOf(
                resultTokens.map { ProductForEnrichment(token = it, postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID) },
            )
            assertThat(query).isEqualTo(QUERY)
            assertThat(onClickEventName).isEqualTo(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
            assertThat(showVerticalImagery).isNull()
        }
    }

    @Test
    fun `needs five results after removing the current product`() {
        stubSearchResults(resultTokens.take(4) + currentProductToken)

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `produces five results`() {
        stubSearchResults(resultTokens.take(5))

        val data = recommender.produces(newContext()) as ProductPageContinueYourBrandPageSearchSduiData

        assertThat(data.recoveryKeys).hasSize(5)
    }

    @Test
    fun `finalAdjustment keeps results the mini shop also shows`() {
        val miniShopCarousel = BrandBestsellersUpdatedData(
            recommenderClassName = "ProductPageMiniShopBrandBestsellersSduiProducerRecommender",
            recoveryKeys = resultTokens.take(4).map { ProductForEnrichment(token = it) },
            ctaLink = "https://faire.com/brand",
        )

        val adjusted = recommender.finalAdjustment(newContext(), buildData(resultTokens), listOf(miniShopCarousel))

        assertThat(adjusted!!.recoveryKeys.map { it.token }).containsExactlyElementsOf(resultTokens)
    }

    @Test
    fun `finalAdjustment drops the carousel when filtering leaves fewer than five products`() {
        val context = newContext()
        val data = buildData(resultTokens)
        context.setModifiedRecoveryKeys(data, data.recoveryKeys.take(4))

        assertThat(recommender.finalAdjustment(context, data, listOf())).isNull()
    }

    @Test
    fun `finalAdjustment keeps data hidden for the experiment that would show five products`() {
        val context = newContext()
        val data = buildData(resultTokens).copy(isHiddenForExperiment = true)
        context.setModifiedRecoveryKeys(data, data.recoveryKeys.take(5))

        val adjusted = recommender.finalAdjustment(context, data, listOf())!!

        assertThat(adjusted.isHiddenForExperiment).isTrue()
        assertThat(adjusted.recoveryKeys).hasSize(5)
    }

    @Test
    fun `finalAdjustment drops data hidden for the experiment when filtering leaves fewer than five products`() {
        val context = newContext()
        val data = buildData(resultTokens).copy(isHiddenForExperiment = true)
        context.setModifiedRecoveryKeys(data, data.recoveryKeys.take(4))

        assertThat(recommender.finalAdjustment(context, data, listOf())).isNull()
    }

    @Test
    fun `finalAdjustment keeps the carousel at exactly five products`() {
        val context = newContext()
        val data = buildData(resultTokens)
        context.setModifiedRecoveryKeys(data, data.recoveryKeys.take(5))

        assertThat(recommender.finalAdjustment(context, data, listOf())!!.recoveryKeys).hasSize(5)
    }

    @Test
    fun `finalAdjustment caps the carousel at thirty products`() {
        val manyTokens = List(40) { Token.generate<PRODUCT>() }

        val adjusted = recommender.finalAdjustment(newContext(), buildData(manyTokens), listOf())

        assertThat(adjusted!!.recoveryKeys.map { it.token }).containsExactlyElementsOf(manyTokens.take(30))
    }

    @Test
    fun `convert builds a carousel titled with the query and logged as continue your search`() {
        val products = resultTokens.map { ProductForEnrichment(token = it) }

        val component = recommender.convert(newContext(), buildData(resultTokens), stubBatch(products)).single()

        with(component) {
            assertThat(carouselComponent!!.title?.text).isEqualTo(TITLE)
            assertThat(carouselComponent!!.tiles).hasSize(resultTokens.size)
            assertThat(loggingData?.componentName).isEqualTo(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
            assertThat(
                loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer,
            ).isEqualTo(ProductSurfaceContainer.PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
        }
    }

    @ParameterizedTest(name = "hidden for experiment = {0}")
    @ValueSource(booleans = [false, true])
    fun `convert distinguishes typeahead carousel logging from search results`(hidden: Boolean) {
        val data = buildData(resultTokens).copy(
            origin = BrandPageSearchContext.Origin.SUGGESTIONS,
            isHiddenForExperiment = hidden,
        )

        val component = recommender.convert(newContext(), data, stubBatch(data.recoveryKeys)).single()

        assertThat(data.onClickEventName).isEqualTo("pdp_continue_your_search_typeahead_carousel")
        assertThat(component.loggingData!!.componentName).isEqualTo(data.onClickEventName)
        with(component.loggingData!!.componentContainerDefinition!!.productContainerDefinition!!) {
            assertThat(productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
            assertThat(productContainerVariant!!.name)
                .isEqualTo("PRODUCT_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_TYPEAHEAD")
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `typeahead assigns only its own experiment on view in both arms`(hidden: Boolean) {
        val data = buildData(resultTokens).copy(
            origin = BrandPageSearchContext.Origin.SUGGESTIONS,
            isHiddenForExperiment = hidden,
        )

        val component = recommender.convert(newContext(), data, stubBatch(data.recoveryKeys)).single()

        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(BRAND_PAGE_TYPEAHEAD_PRODUCT_SUGGESTIONS_XP_261124.name)
        assertThat(component.carouselComponent == null).isEqualTo(hidden)
    }

    @ParameterizedTest
    @CsvSource("false,false", "false,true", "true,false", "true,true")
    fun `typeahead Shop all results CTA returns to the brand search`(mobileApp: Boolean, slateEnabled: Boolean) {
        every { requestInformationProvider.getIfInScope() } returns mockk { every { isMobileApp } returns mobileApp }
        every { carouselSessionDataProvider.get() } returns FakeRetailerSessionData(retailerToken)
        every { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns slateEnabled
        val data = buildData(resultTokens).copy(origin = BrandPageSearchContext.Origin.SUGGESTIONS)
        val platform = if (mobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB

        val carousel = recommender.convert(newContext(platform = platform), data, stubBatch(data.recoveryKeys))
            .single().carouselComponent!!

        val onClick = if (slateEnabled) {
            assertThat(carousel.action!!.label).isEqualTo("Shop all results")
            carousel.action!!.onClick
        } else {
            if (mobileApp) {
                assertThat(carousel.ctaButton!!.icon!!.type).isEqualTo(FaireIcon.Type.ARROW)
            } else {
                assertThat(carousel.ctaButton!!.text).isEqualTo("Shop all results")
            }
            carousel.ctaButton!!.onClick
        }
        val link = CURRENT_ORIGIN.toHttpUrl().resolve(onClick.single().navigate!!.link!!)!!
        with(link) {
            assertThat(pathSegments).containsExactly("brand", brandToken.id)
            assertThat(queryParameter("q")).isEqualTo(QUERY)
            assertThat(queryParameter("scrollToGrid")).isEqualTo("true")
            assertThat(queryParameter("fc")).isEqualTo("true")
        }
        assertThat(carousel.tiles.mapNotNull { it.buttonTile }).isEmpty()
    }

    @Test
    fun `web Back to my search restores the full query and filters with URL encoding`() {
        val query = "candles & gifts + café / " + "a".repeat(40)
        val filterKeys = listOf("category:Home, Decor", "sorting:newest", "name:Bath & Body")
        val data = buildData(resultTokens, query).copy(filterKeys = filterKeys)

        val component = recommender.convert(newContext(), data, stubBatch(data.recoveryKeys)).single()
        val cta = component.carouselComponent!!.ctaButton!!

        with(cta) {
            assertThat(text).isEqualTo("Back to my search")
            assertThat(contentDescription).isEqualTo("CAROUSEL_CTA_BUTTON")
            assertThat(loggingData).isNotNull()
        }
        val link = cta.onClick.single().navigate!!.link!!
        assertThat(link).startsWith("/brand/${brandToken.id}?")
        with(CURRENT_ORIGIN.toHttpUrl().resolve(link)!!) {
            assertThat(pathSegments).containsExactly("brand", brandToken.id)
            assertThat(queryParameter("q")).isEqualTo(query)
            assertThat(queryParameter("filters")).isEqualTo(filterKeys.joinToString(","))
            assertThat(queryParameter("scrollToGrid")).isEqualTo("true")
            assertThat(queryParameter("fc")).isEqualTo("true")
            assertThat(queryParameterNames).doesNotContain("refS")
        }
    }

    @Test
    fun `web Back to my search omits filters when the search has none`() {
        val data = buildData(resultTokens).copy(filterKeys = listOf())

        val component = recommender.convert(newContext(), data, stubBatch(data.recoveryKeys)).single()
        val relativeLink = component.carouselComponent!!.ctaButton!!.onClick.single().navigate!!.link!!
        assertThat(relativeLink).startsWith("/brand/${brandToken.id}?")
        val link = CURRENT_ORIGIN.toHttpUrl().resolve(relativeLink)!!

        with(link) {
            assertThat(queryParameter("q")).isEqualTo(QUERY)
            assertThat(queryParameterNames).doesNotContain("filters")
        }
    }

    @ParameterizedTest(name = "Slate carousel enabled = {0}")
    @ValueSource(booleans = [false, true])
    fun `native Back to my search preserves the original search`(slateCarouselEnabled: Boolean) {
        every { requestInformationProvider.getIfInScope() } returns mockk { every { isMobileApp } returns true }
        every { navigationResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        every { carouselSessionDataProvider.get() } returns FakeRetailerSessionData(retailerToken)
        every { settings.get(any<RetailerSessionData>(), SDUI_SLATE_CAROUSEL_261006) } returns slateCarouselEnabled
        val query = "candles & gifts + café / " + "a".repeat(40)
        val filterKeys = listOf("category:Home, Decor", "sorting:newest")
        val data = buildData(resultTokens, query).copy(filterKeys = filterKeys)

        val component = recommender.convert(
            newContext(platform = LayoutElement.Platform.APP),
            data,
            stubBatch(data.recoveryKeys),
        ).single()

        val carousel = component.carouselComponent!!
        val onClick = if (slateCarouselEnabled) {
            val action = carousel.action!!
            assertThat(action.label).isEqualTo("Back to my search")
            action.onClick
        } else {
            val cta = carousel.ctaButton!!
            with(cta) {
                assertThat(variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
                assertThat(text).isNull()
                assertThat(iconAndText).isNull()
                assertThat(icon?.type).isEqualTo(FaireIcon.Type.ARROW)
                assertThat(contentDescription).isEqualTo("CAROUSEL_CTA_BUTTON")
            }
            cta.onClick
        }
        val link = onClick.single().navigate!!.link!!
        assertThat(link).startsWith("https://www.faire.com/brand/${brandToken.id}?")
        with(link.toHttpUrl()) {
            assertThat(queryParameter("q")).isEqualTo(query)
            assertThat(queryParameter("filters")).isEqualTo(filterKeys.joinToString(","))
        }
        assertThat(carousel.tiles).hasSize(resultTokens.size)
        assertThat(carousel.tiles.mapNotNull { it.buttonTile }).isEmpty()
    }

    @Test
    fun `convert renders evaluate tiles without brand info, like the mini shop`() {
        val products = resultTokens.map { ProductForEnrichment(token = it) }

        val component = recommender.convert(newContext(), buildData(resultTokens), stubBatch(products)).single()

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).hasSize(resultTokens.size)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile?.variant).isEqualTo(ProductTileVariant.EVALUATE_TILE)
            assertThat(tile.productTile?.brandInfo).isNull()
        }
    }

    @Test
    fun `convert cuts a query longer than the max length and ends it with an ellipsis`() {
        val longQuery = "hand poured soy candles with cotton wicks and gift boxes"

        val title = convertTitle(longQuery)

        assertThat(title).isEqualTo("Continue your search for “hand poured soy candles with cotton wick…”")
    }

    @Test
    fun `convert drops trailing spaces before the ellipsis`() {
        val query = "a".repeat(39) + " candles"

        assertThat(convertTitle(query)).isEqualTo("Continue your search for “${"a".repeat(39)}…”")
    }

    @Test
    fun `convert does not split an emoji at the cut`() {
        val query = "a".repeat(39) + "\uD83D\uDE00" + "b"

        assertThat(convertTitle(query)).isEqualTo("Continue your search for “${"a".repeat(39)}…”")
    }

    @Test
    fun `convert keeps a query at exactly the max length`() {
        val query = "a".repeat(40)

        assertThat(convertTitle(query)).isEqualTo("Continue your search for “$query”")
    }

    @Test
    fun `convert keeps the full query when the max length is zero`() {
        every { settings.get(PDP_CONTINUE_YOUR_SEARCH_TITLE_MAX_QUERY_LENGTH) } returns 0
        val longQuery = "hand poured soy candles with cotton wicks and gift boxes"

        assertThat(convertTitle(longQuery)).isEqualTo("Continue your search for “$longQuery”")
    }

    @Test
    fun `convert assigns the experiment when the carousel is viewed`() {
        val products = resultTokens.map { ProductForEnrichment(token = it) }

        val component = recommender.convert(newContext(), buildData(resultTokens), stubBatch(products)).single()

        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
    }

    @ParameterizedTest(name = "mobile app = {0}")
    @ValueSource(booleans = [false, true])
    fun `convert renders data hidden for the experiment as an invisible component that assigns it on view`(isMobileApp: Boolean) {
        val products = resultTokens.map { ProductForEnrichment(token = it) }
        val hidden = buildData(resultTokens).copy(isHiddenForExperiment = true)

        val platform = if (isMobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB
        val component = recommender.convert(newContext(platform = platform), hidden, stubBatch(products)).single()

        with(component) {
            assertThat(carouselComponent).isNull()
            assertThat(gridComponent).isNull()
            assertThat(onView.mapNotNull { it.assignSetting?.settingName })
                .containsExactly(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027.name)
            assertThat(loggingData?.componentName).isEqualTo(PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL)
        }
    }

    @Test
    fun `convert renders nothing hidden for the experiment when no tiles can be recovered`() {
        val hidden = buildData(resultTokens).copy(isHiddenForExperiment = true)

        assertThat(recommender.convert(newContext(), hidden, TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `produces carries the filter keys for the next hop`() {
        val context = newContext(searchContext = brandPageSearchContext().copy(filterKeys = listOf("sorting:newest")))

        val data = recommender.produces(context) as ProductPageContinueYourBrandPageSearchSduiData

        with(data) {
            assertThat(filterKeys).containsExactly("sorting:newest")
        }
    }

    @Test
    fun `convert stamps the brand page search context onto app tile links`() {
        every { requestInformationProvider.getIfInScope() } returns mockk { every { isMobileApp } returns true }
        every { navigationResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
        val products = resultTokens.map { ProductForEnrichment(token = it) }

        val component = recommender.convert(
            newContext(platform = LayoutElement.Platform.APP),
            buildData(resultTokens),
            stubBatch(products),
        ).single()

        val links = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productTile?.let { tile.onClick.single().navigate!!.link!!.toHttpUrl() }
        }
        assertThat(links.map { it.pathSegments.last() }).containsExactlyElementsOf(resultTokens.map { it.id })
        assertThat(links).allSatisfy { link ->
            assertThat(link.queryParameter("requestId")).isEqualTo(REQUEST_ID)
            assertThat(link.queryParameter("bQ")).isEqualTo(QUERY)
            assertThat(link.queryParameterValues("bF")).containsExactly("category:Home Decor")
        }
    }

    @Test
    fun `convert adds no navigate action to web tiles`() {
        val products = resultTokens.map { ProductForEnrichment(token = it) }

        val component = recommender.convert(newContext(), buildData(resultTokens), stubBatch(products)).single()

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).hasSize(resultTokens.size)
        assertThat(tiles).allSatisfy { assertThat(it.onClick).isEmpty() }
    }

    @Test
    fun `convert returns nothing when no tiles can be recovered`() {
        assertThat(recommender.convert(newContext(), buildData(resultTokens), TileBatch.EMPTY)).isEmpty()
    }

    private fun assertIneligibleRequestSkipsSettingAndSearch() {
        assertThat(carouselSettingReads).isEqualTo(0)
        assertThat(searchCalls).isEmpty()
    }

    private fun stubCarouselSetting(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_CONTINUE_YOUR_SEARCH_BRAND_CAROUSEL_261027) } answers {
            carouselSettingReads++
            enabled
        }
    }

    private fun stubSearchResults(tokens: List<Token<PRODUCT>>) {
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.PDP_CONTINUE_BRAND_PAGE_SEARCH,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                query = any(),
                category = any(),
                requestId = any(),
                filterKeys = any(),
                includeSalesPaused = any(),
                rankingBoost = any(),
                returnRetrievalAndRankingDebugInfo = any(),
                referrer = any(),
                returnSettingsToAssignOnGridView = any(),
            )
        } answers {
            searchCalls.add(
                SearchCall(
                    brandToken = arg(1),
                    retailerToken = arg(2),
                    paginationData = arg(3),
                    query = arg(4),
                    category = arg(5),
                    requestId = arg(6),
                    filterKeys = arg(7),
                    includeSalesPaused = arg(8),
                    rankingBoost = arg(9),
                    returnRetrievalAndRankingDebugInfo = arg(10),
                    referrer = arg(11),
                    returnSettingsToAssignOnGridView = arg(12),
                ),
            )
            SearchBrandProductsClient.SearchBrandProductResponse(
                productTokens = tokens,
                paginationData = ResponsePaginationData(
                    pageNumber = 1L,
                    pageSize = 60L,
                    pageCount = 1L,
                    totalResults = tokens.size.toLong(),
                ),
                requestId = REQUEST_ID,
                postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
            )
        }
    }

    private fun buildData(
        tokens: List<Token<PRODUCT>>,
        query: String = QUERY,
    ): ProductPageContinueYourBrandPageSearchSduiData =
        ProductPageContinueYourBrandPageSearchSduiData(
            recommenderClassName = "ProductPageContinueYourBrandPageSearchSduiProducerRecommender",
            recoveryKeys = tokens.map { ProductForEnrichment(token = it) },
            query = query,
            filterKeys = listOf("category:Home Decor"),
        )

    private fun convertTitle(query: String): String? {
        val products = resultTokens.map { ProductForEnrichment(token = it) }
        return recommender.convert(newContext(), buildData(resultTokens, query), stubBatch(products))
            .single()
            .carouselComponent
            ?.title
            ?.text
    }

    private fun brandPageSearchContext(): BrandPageSearchContext = BrandPageSearchContext(
        query = QUERY,
    )

    private fun stubBatch(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = product.token.id, brandToken = brandToken.id),
                ),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun newContext(
        searchContext: BrandPageSearchContext? = brandPageSearchContext(),
        isSDUI: Boolean = true,
        retailerToken: Token<RETAILER>? = this.retailerToken,
        productToken: Token<PRODUCT>? = currentProductToken,
        brand: LayoutBrand? = LayoutBrand(token = brandToken.id, name = "Test Brand"),
        platform: LayoutElement.Platform? = null,
    ): LayoutCompilerContext {
        val context = TestLayoutCompilerContext(retailerToken)
        if (platform != null) context.setPlatform(platform)
        context.setRequest(ProductPageLayoutRequest(isSDUI = isSDUI, brandPageSearchContext = searchContext))
        if (productToken != null) context.setIdentifier(productToken.id)
        context.setBrand(brand)
        context.setRequestId(REQUEST_ID)
        return context
    }

    private data class SearchCall(
        val brandToken: Token<BRAND>,
        val retailerToken: Token<RETAILER>?,
        val paginationData: RequestPaginationData,
        val query: String?,
        val category: String?,
        val requestId: String?,
        val filterKeys: List<String>,
        val includeSalesPaused: Boolean?,
        val rankingBoost: SearchMakerProductsRequest.RankingBoost?,
        val returnRetrievalAndRankingDebugInfo: Boolean,
        val referrer: SearchRequestReferrer?,
        val returnSettingsToAssignOnGridView: Boolean,
    )

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData =
            retailerTokenOptional?.let { FakeRetailerSessionData(it) } ?: FakeLoggedOutSessionData
        override val retailer: LayoutRetailer? = retailerTokenOptional?.let { LayoutRetailer(token = it.id) }
    }
}
