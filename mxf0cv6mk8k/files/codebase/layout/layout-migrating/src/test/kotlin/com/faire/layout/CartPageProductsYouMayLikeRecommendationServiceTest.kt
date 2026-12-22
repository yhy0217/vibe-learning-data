package com.faire.layout

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventLayoutTakeover
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSetting.ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MARKETS
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeRecommendationService
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.product.ProductRecommendationHelper
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivityFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val REQUEST_ID = "request-id"
private const val HOMEPAGE_PRODUCT_COUNT = 80
private const val MAX_PRODUCT_TOKENS_FOR_DISPLAY = 10
private const val MAIN_TEXT = "Products you may like"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CartPageProductsYouMayLikeRecommendationServiceTest {
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>(relaxed = true)
    private val promotionalEventLayoutTakeover = mockk<PromotionalEventLayoutTakeover>(relaxed = true)
    private val productRecommendationHelper = mockk<ProductRecommendationHelper>(relaxed = true)
    private val productsYouMayLikeHelper = mockk<ProductsYouMayLikeHelper>(relaxed = true)
    private val retailerPreSignupActivityFetcher = mockk<RetailerPreSignupActivityFetcher>(relaxed = true)
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>(relaxed = true)
    private val settings = mockk<Settings>(relaxed = true)
    private val clock = TestClock()

    private val service = CartPageProductsYouMayLikeRecommendationService(
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        promotionalEventLayoutTakeover = promotionalEventLayoutTakeover,
        productRecommendationHelper = productRecommendationHelper,
        productsYouMayLikeHelper = productsYouMayLikeHelper,
        retailerPreSignupActivityFetcher = retailerPreSignupActivityFetcher,
        layoutEntitiesProvider = layoutEntitiesProvider,
        clock = clock,
        settings = settings,
        redisOnlyCacheProvider = FakeRedisOnlyCacheProvider(),
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = LayoutRetailer(
        token = retailerToken.id,
        ownerUserToken = Token.generate<USER>().id,
        countryCode = "USA",
    )
    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { context.retailer } returns retailer
        every { context.requestId } returns REQUEST_ID
        every { context.retailerToken } returns retailerToken
        every { context.platform } returns LayoutElement.Platform.APP
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns retailer
        every { productsYouMayLikeHelper.getProductsYouMayLikeMainText() } returns MAIN_TEXT
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns NullablePromotionalEvent(promotionalEvent = null)
        stubCacheToggle(isEnabled = true)
    }

    @Test
    fun `resolveCarousel returns null when the retailer has no owner`() {
        stubHelper(listOf(newProductTokens()))
        every { context.retailer } returns LayoutRetailer(token = retailerToken.id, countryCode = "USA")

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `resolveCarousel passes all helper tokens to real-time ranking and keeps the ranked order`() {
        val helperProductTokens = newProductTokens()
        stubHelper(listOf(helperProductTokens))
        val rankingInputProductTokens = mutableListOf<String>()
        val rankedProductTokens = helperProductTokens.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY).reversed()
        stubRanking { input ->
            rankingInputProductTokens.addAll(input)
            rankedProductTokens
        }

        val carousel = service.resolveCarousel(context)!!

        assertThat(rankingInputProductTokens).containsExactlyElementsOf(helperProductTokens)
        assertThat(carousel.productTokens.map { it.id }).containsExactlyElementsOf(rankedProductTokens)
        assertThat(carousel.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)
        assertThat(carousel.mainText).isEqualTo(MAIN_TEXT)
    }

    @Test
    fun `resolveCarousel on web ignores real-time ranking and returns every helper token in helper order`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        val helperProductTokens = newProductTokens()
        stubHelper(listOf(helperProductTokens))
        stubRanking { input -> input.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY).reversed() }

        val carousel = service.resolveCarousel(context)!!

        assertThat(carousel.productTokens.map { it.id }).containsExactlyElementsOf(helperProductTokens)
        assertThat(carousel.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)
    }

    @Test
    fun `resolveCarousel uses the markets onClick event name when a promotional event takes over the homepage`() {
        stubHelper(listOf(newProductTokens()))
        stubPromotionalTakeover()
        stubRanking { input -> input.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY) }

        val carousel = service.resolveCarousel(context)!!

        assertThat(carousel.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MARKETS)
    }

    @Test
    fun `resolveCarousel serves later calls for the same retailer from the cache`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        val firstProductTokens = newProductTokens()
        stubHelper(listOf(firstProductTokens, newProductTokens()))

        val firstCarousel = service.resolveCarousel(context)
        val secondCarousel = service.resolveCarousel(context)

        assertThat(firstCarousel!!.productTokens.map { it.id }).containsExactlyElementsOf(firstProductTokens)
        assertThat(secondCarousel).isEqualTo(firstCarousel)
    }

    @Test
    fun `resolveCarousel recomputes the helper tokens on every call when the cache toggle is off`() {
        stubCacheToggle(isEnabled = false)
        every { context.platform } returns LayoutElement.Platform.WEB
        val firstProductTokens = newProductTokens()
        val secondProductTokens = newProductTokens()
        stubHelper(listOf(firstProductTokens, secondProductTokens))

        val firstCarousel = service.resolveCarousel(context)
        val secondCarousel = service.resolveCarousel(context)

        assertThat(firstCarousel!!.productTokens.map { it.id }).containsExactlyElementsOf(firstProductTokens)
        assertThat(secondCarousel!!.productTokens.map { it.id }).containsExactlyElementsOf(secondProductTokens)
    }

    @Test
    fun `resolveCarousel caches an empty helper result for ten minutes`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        stubHelper(listOf(null, newProductTokens()))

        assertThat(service.resolveCarousel(context)).isNull()
        clock.advance(Duration.ofMinutes(9L))

        assertThat(service.resolveCarousel(context)).isNull()
    }

    @Test
    fun `resolveCarousel reloads a cached empty helper result after ten minutes and caches the new tokens`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        val reloadedProductTokens = newProductTokens()
        stubHelper(listOf(null, reloadedProductTokens, newProductTokens()))

        assertThat(service.resolveCarousel(context)).isNull()
        clock.advance(Duration.ofMinutes(10L))
        val reloadedCarousel = service.resolveCarousel(context)
        val cachedCarousel = service.resolveCarousel(context)

        assertThat(reloadedCarousel!!.productTokens.map { it.id }).containsExactlyElementsOf(reloadedProductTokens)
        assertThat(cachedCarousel).isEqualTo(reloadedCarousel)
    }

    @Test
    fun `resolveCarousel caches no carousel when the retailer lookup fails and reloads it after ten minutes`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        val helperProductTokens = newProductTokens()
        stubHelper(listOf(helperProductTokens))
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returnsMany listOf(null, retailer)

        assertThat(service.resolveCarousel(context)).isNull()
        clock.advance(Duration.ofMinutes(9L))
        assertThat(service.resolveCarousel(context)).isNull()
        clock.advance(Duration.ofMinutes(1L))
        val carousel = service.resolveCarousel(context)

        assertThat(carousel!!.productTokens.map { it.id }).containsExactlyElementsOf(helperProductTokens)
    }

    @Test
    fun `resolveCarousel keeps a separate cache entry for each retailer`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        val otherRetailer = LayoutRetailer(
            token = otherRetailerToken.id,
            ownerUserToken = Token.generate<USER>().id,
            countryCode = "USA",
        )
        val otherContext = mockk<LayoutCompilerContext>(relaxed = true)
        every { otherContext.retailer } returns otherRetailer
        every { otherContext.retailerToken } returns otherRetailerToken
        every { otherContext.platform } returns LayoutElement.Platform.WEB
        every { context.platform } returns LayoutElement.Platform.WEB
        every { layoutEntitiesProvider.getLayoutRetailer(otherRetailerToken) } returns otherRetailer
        stubCacheToggle(isEnabled = true, forRetailerToken = otherRetailerToken)
        val productTokens = newProductTokens()
        val otherProductTokens = newProductTokens()
        stubHelper(listOf(productTokens, newProductTokens()))
        stubHelper(listOf(otherProductTokens, newProductTokens()), forRetailerToken = otherRetailerToken)

        repeat(2) { _ ->
            assertThat(service.resolveCarousel(context)!!.productTokens.map { it.id })
                .containsExactlyElementsOf(productTokens)
            assertThat(service.resolveCarousel(otherContext)!!.productTokens.map { it.id })
                .containsExactlyElementsOf(otherProductTokens)
        }
    }

    @Test
    fun `resolveCarousel keeps serving cached non-empty helper tokens after ten minutes`() {
        every { context.platform } returns LayoutElement.Platform.WEB
        val firstProductTokens = newProductTokens()
        stubHelper(listOf(firstProductTokens, newProductTokens()))

        service.resolveCarousel(context)
        clock.advance(Duration.ofHours(12L))
        val carousel = service.resolveCarousel(context)

        assertThat(carousel!!.productTokens.map { it.id }).containsExactlyElementsOf(firstProductTokens)
    }

    @Test
    fun `resolveCarousel applies promotional takeover and real-time ranking to cached helper tokens on every call`() {
        val cachedProductTokens = newProductTokens()
        stubHelper(listOf(cachedProductTokens, newProductTokens()))
        stubRanking { input -> input.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY) }

        val firstCarousel = service.resolveCarousel(context)!!

        stubRanking { input -> input.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY).reversed() }
        stubPromotionalTakeover()

        val secondCarousel = service.resolveCarousel(context)!!

        assertThat(firstCarousel.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)
        assertThat(firstCarousel.productTokens.map { it.id })
            .containsExactlyElementsOf(cachedProductTokens.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY))
        assertThat(secondCarousel.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE_MARKETS)
        assertThat(secondCarousel.productTokens.map { it.id })
            .containsExactlyElementsOf(cachedProductTokens.take(MAX_PRODUCT_TOKENS_FOR_DISPLAY).reversed())
    }

    private fun newProductTokens(): List<String> = List(HOMEPAGE_PRODUCT_COUNT) { Token.generate<PRODUCT>().id }

    private fun stubCacheToggle(isEnabled: Boolean, forRetailerToken: Token<RETAILER> = retailerToken) {
        every { settings.get(forRetailerToken, ENABLE_CART_PAGE_PYML_PRODUCT_TOKENS_CACHE_261124) } returns isEnabled
    }

    private fun stubHelper(results: List<List<String>?>, forRetailerToken: Token<RETAILER> = retailerToken) {
        every {
            productsYouMayLikeHelper.getProductsYouMayLikeProductTokens(
                retailerToken = forRetailerToken,
                retailer = any(),
                retailerPreSignUpActivity = any(),
            )
        } returnsMany results.map { productTokens -> productTokens?.map { it.toToken<PRODUCT>() } }
    }

    private fun stubRanking(rank: (List<String>) -> List<String>) {
        every {
            productRecommendationHelper.rankProductsInRealTime(
                productTokens = any(),
                retailerToken = any(),
                retailer = any(),
                categoryPathIdentifier = any(),
                requestId = any(),
                sourceName = any(),
                minProducts = any(),
                maxProducts = any(),
            )
        } answers { rank(firstArg()) }
    }

    private fun stubPromotionalTakeover() {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns
            NullablePromotionalEvent(promotionalEvent = mockk(relaxed = true))
        every { promotionalEventLayoutTakeover.getHomepageTakeoverDisplayPage(any(), any()) } returns
            FAIRE_MARKET_HOMEPAGE_V2
    }
}
