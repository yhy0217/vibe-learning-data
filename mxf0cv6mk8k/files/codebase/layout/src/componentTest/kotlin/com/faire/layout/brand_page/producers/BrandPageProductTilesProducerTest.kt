package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.enrichment.products.producers.EvaluateContext
import com.faire.enrichment.products.producers.InStockLeadTimeTextProvider
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ProductTileServiceResults
import com.faire.layout.brand_page.ProductLeadTimeOverridesLoader
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.NoopStringTranslatorModule
import com.faire.product.LeadTimeBounds
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.RetrievalAndRankingDebugInfo
import com.faire.proto.layout.LayoutBrand
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.settings.EnableBrandPageShipDateFilterSetting.ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028
import com.faire.settings.SettingsMutator
import com.faire.test.DefaultFaireTestModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageProductTilesProducerTest {
    private val tileService = mockk<TileService>()
    private val productTileContainerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val productLeadTimeOverridesLoader = mockk<ProductLeadTimeOverridesLoader>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(NoopStringTranslatorModule)
            bind<TileService>().toInstance(tileService)
            bind<ProductTileContainerStyleApplier>().toInstance(productTileContainerStyleApplier)
            bind<LayoutEntitiesProvider>().toInstance(layoutEntitiesProvider)
            bind<ProductLeadTimeOverridesLoader>().toInstance(productLeadTimeOverridesLoader)
        }
    }

    @Inject
    private lateinit var producer: BrandPageProductTilesProducer

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        sessionDataProvider.setRetailerUser()
        every { productLeadTimeOverridesLoader.loadOverrides(any()) } returns mapOf()
    }

    @Test
    fun `passes product tokens and new arrivals request scope then returns styled tiles`() {
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val leanTiles = listOf(productToken1, productToken2).map {
            LeanProductTile(product = LeanProductTile.LeanProduct(token = it.id))
        }
        val styledTiles = listOf(
            LeanProductTile(product = LeanProductTile.LeanProduct(token = "styled-1")),
        )
        val brands = mapOf("b1" to LeanProductTile.Brand(token = "b1"))
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = listOf(productToken1.id, productToken2.id),
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                renderingConfig = LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = brands)
        every { productTileContainerStyleApplier.applyForGridSurface(leanTiles) } returns styledTiles

        val result = producer.produces(
            searchResponse = searchResponse(listOf(productToken1, productToken2)),
            brandToken = brandToken,
            filterKeys = listOf(SearchFilterKeys.NEW_ARRIVALS_KEY),
        )

        assertThat(result.productTiles).isEqualTo(styledTiles)
        assertThat(result.brands).isEqualTo(brands)
    }

    @Test
    fun `passes evaluate request scope when filter keys are empty`() {
        val productToken = Token.generate<PRODUCT>()
        val leanTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id)))
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = listOf(productToken.id),
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = mapOf())
        every { productTileContainerStyleApplier.applyForGridSurface(leanTiles) } returns leanTiles

        val result = producer.produces(
            searchResponse = searchResponse(listOf(productToken)),
            brandToken = brandToken,
            filterKeys = listOf(),
        )

        assertThat(result.productTiles).isEqualTo(leanTiles)
        assertThat(result.brands).isEmpty()
    }

    @Test
    fun `forwards the search response debug info so tiles can render the ranking overlay`() {
        val productToken = Token.generate<PRODUCT>()
        val leanTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = productToken.id)))
        // Pinned rather than any(): if the producer stops forwarding the debug info this stub no
        // longer matches and the test fails, which is the regression we care about.
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = listOf(productToken.id),
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
                retrievalAndRankingDebugInfo = TEST_DEBUG_INFO,
            )
        } returns ProductTileServiceResults(productTiles = leanTiles, brands = mapOf())
        every { productTileContainerStyleApplier.applyForGridSurface(leanTiles) } returns leanTiles

        val result = producer.produces(
            searchResponse = searchResponse(
                productTokens = listOf(productToken),
                retrievalAndRankingDebugInfo = TEST_DEBUG_INFO,
            ),
            brandToken = brandToken,
            filterKeys = listOf(),
        )

        assertThat(result.productTiles).isEqualTo(leanTiles)
    }

    @Test
    fun `ship date filter gives ship-now tiles the brand's in-stock lead time range`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = "$RANGE_KEY:lowerBound=2:upperBound=3",
        )
    }

    @Test
    fun `ship date filter gives a single lead time when the brand's bounds match`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 3, upperBoundLeadTimeDays = 3),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = "$WITHIN_KEY:days=3",
        )
    }

    @Test
    fun `ship date filter gives the upper bound when the brand's lower bound is zero`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 0, upperBoundLeadTimeDays = 2),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = "$WITHIN_KEY:days=2",
        )
    }

    @Test
    fun `ship date filter gives ships today when both of the brand's bounds are zero`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 0, upperBoundLeadTimeDays = 0),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = TODAY_KEY,
        )
    }

    @Test
    fun `ship date filter gives ships asap for a brand with no lead time`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = null, upperBoundLeadTimeDays = null),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = SHIPS_ASAP_KEY,
        )
    }

    @Test
    fun `ship date filter gives ships asap for a brand with no upper bound`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = null),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = SHIPS_ASAP_KEY,
        )
    }

    @Test
    fun `no in-stock lead time text without the ship date filter`() {
        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3),
            filterKeys = listOf(),
            expectedText = null,
        )
    }

    @Test
    fun `no in-stock lead time text with the ship date filter while the ship date filter setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PAGE_SHIP_DATE_FILTER_261028, false)

        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = null,
        )
    }

    @Test
    fun `no in-stock lead time text with the ship date filter for a logged-out session`() {
        sessionDataProvider.setLoggedOutUser()

        assertInStockLeadTimeText(
            brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3),
            filterKeys = listOf(SHIP_DATE_KEY),
            expectedText = null,
        )
    }

    @Test
    fun `without a product override uses the brand's lead time`() {
        val productToken = Token.generate<PRODUCT>()
        val brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3)
        every { productLeadTimeOverridesLoader.loadOverrides(setOf(productToken)) } returns mapOf()

        val text = inStockLeadTimeText(brand, productToken)

        assertThat(text).isEqualTo("$RANGE_KEY:lowerBound=2:upperBound=3")
    }

    @Test
    fun `a product override replaces the brand's override lead time`() {
        val productToken = Token.generate<PRODUCT>()
        val brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3)
        every { productLeadTimeOverridesLoader.loadOverrides(setOf(productToken)) } returns mapOf(
            productToken to LeadTimeBounds(lowerBoundLeadTimeDays = 5, upperBoundLeadTimeDays = 7),
        )

        val text = inStockLeadTimeText(brand, productToken)

        assertThat(text).isEqualTo("$RANGE_KEY:lowerBound=5:upperBound=7")
    }

    @Test
    fun `an override falls back to the brand for the bound an override leaves empty`() {
        val productToken = Token.generate<PRODUCT>()
        val brand = brand(lowerBoundLeadTimeDays = 2, upperBoundLeadTimeDays = 3)
        every { productLeadTimeOverridesLoader.loadOverrides(setOf(productToken)) } returns mapOf(
            productToken to LeadTimeBounds(lowerBoundLeadTimeDays = null, upperBoundLeadTimeDays = 7),
        )

        val text = inStockLeadTimeText(brand, productToken)

        assertThat(text).isEqualTo("$RANGE_KEY:lowerBound=2:upperBound=7")
    }

    private fun inStockLeadTimeText(brand: LayoutBrand, productToken: Token<PRODUCT>): String? {
        val provider = captureInStockLeadTimeTextProvider(brand, listOf(SHIP_DATE_KEY))
        return provider?.textByProductToken(mapOf(productToken to brand.token!!.toToken()))?.get(productToken)
    }

    private fun brand(lowerBoundLeadTimeDays: Long?, upperBoundLeadTimeDays: Long?): LayoutBrand {
        val brand = LayoutBrand(
            token = Token.generate<BRAND>().id,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
        every { layoutEntitiesProvider.getLayoutBrand(brand.token!!.toToken()) } returns brand
        return brand
    }

    private fun assertInStockLeadTimeText(brand: LayoutBrand, filterKeys: List<String>, expectedText: String?) {
        val productToken = Token.generate<PRODUCT>()
        val provider = captureInStockLeadTimeTextProvider(brand, filterKeys)

        val textByProductToken = provider?.textByProductToken(mapOf(productToken to brand.token!!.toToken()))

        assertThat(textByProductToken?.get(productToken)).isEqualTo(expectedText)
    }

    private fun captureInStockLeadTimeTextProvider(
        brand: LayoutBrand,
        filterKeys: List<String>,
    ): InStockLeadTimeTextProvider? {
        val layoutBrandToken = brand.token!!.toToken<BRAND>()
        val tiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = "ship-now")))
        var capturedContext: RenderingConfigContext? = null
        every {
            tileService.fetchLeanProductTilesWithoutImpressionRecording(
                productTokens = listOf(),
                displayPage = ComponentDisplayPage.BRAND_PAGE,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
                filterRestrictedProducts = any(),
                renderingConfigContext = any(),
                retrievalAndRankingDebugInfo = null,
            )
        } answers {
            capturedContext = arg(4)
            ProductTileServiceResults(productTiles = tiles, brands = mapOf())
        }
        every { productTileContainerStyleApplier.applyForGridSurface(tiles) } returns tiles

        val result = producer.produces(
            searchResponse = searchResponse(listOf()),
            brandToken = layoutBrandToken,
            filterKeys = filterKeys,
        )

        assertThat(result.productTiles).isEqualTo(tiles)
        assertThat(capturedContext?.evaluateContext).isEqualTo(EvaluateContext(brandTokens = setOf(layoutBrandToken)))
        return capturedContext?.inStockLeadTimeTextProvider
    }

    private fun searchResponse(
        productTokens: List<Token<PRODUCT>>,
        retrievalAndRankingDebugInfo: RetrievalAndRankingDebugInfo? = null,
    ): SearchBrandProductsClient.SearchBrandProductResponse {
        return SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = productTokens,
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = productTokens.size.toLong(),
            ),
            requestId = "req-id",
            retrievalAndRankingDebugInfo = retrievalAndRankingDebugInfo,
        )
    }
}

private const val SHIP_DATE_KEY = "ship_date:2026-10-28"
private const val RANGE_KEY = "layout.brand_page.product_tile.in_stock_lead_time.range"
private const val SHIPS_ASAP_KEY = "brand_page.filter.preorder.ships_asap"
private const val TODAY_KEY = "layout.brand_page.product_tile.in_stock_lead_time.today"
private const val WITHIN_KEY = "layout.brand_page.product_tile.in_stock_lead_time.within"

private val TEST_DEBUG_INFO = RetrievalAndRankingDebugInfo(
    rankingDebugInfoForProducts = listOf(
        RankingCandidateDebugInfo(
            steps = listOf(RankingCandidateDebugStepInfo(name = "model", positionAfterStep = 0, scoreAfterStep = 1.0)),
        ),
    ),
)
