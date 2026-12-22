package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.PslySeeMoreCtaBuilder
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.Tile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SEE_MORE_MINIMUM = 10

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubProductCarouselRecommendersTest {
    private val products = List(2) { Token.generate<PRODUCT>() }
    private val productList = StoresLikeYoursHubProductList(products = products, storeType = "gift shops")
    private val hubProducts = StoresLikeYoursHubProducts(
        topReordered = productList,
        popularNearYou = productList,
        matches = productList,
    )
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
    private val context = StoresLikeYoursHubTestContext(retailerSessionData)
    private val productCarouselBuilder = mockk<RecommenderProductCarouselBuilder>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val seeMoreCtaBuilder = mockk<PslySeeMoreCtaBuilder>()
    private val seeMoreLayoutRecommenderUtils = SeeMoreLayoutRecommenderUtils(
        maxNumberOfTokensInCarousel = 100,
        maxNumberOfTokensInSeeMorePage = 100,
        minNumberOfTokensInSeeMorePage = SEE_MORE_MINIMUM,
    )
    private val carouselBuilder = StoresLikeYoursHubProductCarouselBuilder(
        productCarouselBuilder = productCarouselBuilder,
        stringTranslator = NoopStringTranslator(),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        seeMoreCtaBuilder = seeMoreCtaBuilder,
        seeMoreLayoutRecommenderUtils = seeMoreLayoutRecommenderUtils,
    )

    private val topReordered = StoresLikeYoursHubTopReorderedProductsProducerRecommender(carouselBuilder)
    private val popularNearYou = StoresLikeYoursHubPopularNearYouProducerRecommender(carouselBuilder)
    private val matchesYourStyle = StoresLikeYoursHubMatchesYourStyleProducerRecommender(carouselBuilder)

    @Test
    fun `each carousel produces nothing without products`() {
        assertThat(topReordered.produces(context, null)).isNull()
        assertThat(popularNearYou.produces(context, null)).isNull()
        assertThat(matchesYourStyle.produces(context, null)).isNull()
    }

    @Test
    fun `a carousel with no products left produces nothing`() {
        val noProducts = StoresLikeYoursHubProducts(topReordered = null, popularNearYou = null, matches = null)

        assertThat(topReordered.produces(context, noProducts)).isNull()
        assertThat(popularNearYou.produces(context, noProducts)).isNull()
        assertThat(matchesYourStyle.produces(context, noProducts)).isNull()
    }

    @Test
    fun `each carousel produces its own products`() {
        assertThat(topReordered.produces(context, hubProducts)).isEqualTo(
            data(OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS, topReordered),
        )
        assertThat(popularNearYou.produces(context, hubProducts)).isEqualTo(
            data(OnClickEventNames.STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS, popularNearYou),
        )
        assertThat(matchesYourStyle.produces(context, hubProducts)).isEqualTo(
            data(OnClickEventNames.STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS, matchesYourStyle),
        )
    }

    @Test
    fun `each carousel is built with its own copy`() {
        convert(topReordered, OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS, "top_reordered")
        convert(popularNearYou, OnClickEventNames.STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS, "popular_near_you")
        convert(matchesYourStyle, OnClickEventNames.STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS, "matches_your_style")
    }

    @Test
    fun `carousel keeps the legacy tile when the resolver returns no adaptor`() {
        convert(
            topReordered,
            OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS,
            "top_reordered",
            expectedTileAdaptor = null,
        )
    }

    @Test
    fun `each carousel links its shop all button to its own see-more page`() {
        convertWithShopAll(
            topReordered,
            OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS,
            "top_reordered",
            SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED,
        )
        convertWithShopAll(
            popularNearYou,
            OnClickEventNames.STORES_LIKE_YOURS_HUB_POPULAR_NEAR_YOU_PRODUCTS,
            "popular_near_you",
            SeeMoreRecommenderType.STORES_LIKE_YOURS_POPULAR_NEAR_YOU,
        )
        convertWithShopAll(
            matchesYourStyle,
            OnClickEventNames.STORES_LIKE_YOURS_HUB_MATCHES_YOUR_STYLE_PRODUCTS,
            "matches_your_style",
            SeeMoreRecommenderType.PRODUCTS_YOU_MIGHT_KNOW,
        )
    }

    @Test
    fun `a carousel has no shop all button when its see-more page would be empty`() {
        convert(topReordered, OnClickEventNames.STORES_LIKE_YOURS_HUB_TOP_REORDERED_PRODUCTS, "top_reordered")

        verify(exactly = 0) { seeMoreCtaBuilder.build(any(), any(), any()) }
    }

    private fun convertWithShopAll(
        recommender: ComponentProducerRecommender<StoresLikeYoursHubProductCarouselData>,
        componentName: String,
        copyKey: String,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ) {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = retailerSessionData,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns renderableTileAdaptor
        val data = data(componentName, recommender, List(SEE_MORE_MINIMUM) { Token.generate<PRODUCT>() })
        val cta = PslySeeMoreCtaBuilder.Cta(text = "Shop all", link = "/see-more")
        val shopAllButton = SDUIButton()
        every {
            seeMoreCtaBuilder.build(
                title = match { it.startsWith("layout.api.stores_like_yours_hub_$copyKey.title") },
                isMobileApp = false,
                seeMoreRecommenderType = seeMoreRecommenderType,
            )
        } returns cta
        every { seeMoreCtaBuilder.buildButton(cta = cta, isMobile = false) } returns shopAllButton
        val built = listOf(Component())
        every {
            productCarouselBuilder.buildProductCarousel(
                context = any(),
                data = data,
                batch = any(),
                title = any(),
                componentName = componentName,
                componentContainerData = null,
                subtitle = any(),
                variant = Tile.ProductTileVariant.CONDENSED,
                ctaButton = shopAllButton,
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
            )
        } returns built

        assertThat(recommender.convert(context, data, TileBatch.EMPTY)).isSameAs(built)
    }

    private fun convert(
        recommender: ComponentProducerRecommender<StoresLikeYoursHubProductCarouselData>,
        componentName: String,
        copyKey: String,
        expectedTileAdaptor: LoggedInRenderableProductTileAdaptor? = renderableTileAdaptor,
    ) {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = retailerSessionData,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns expectedTileAdaptor
        val data = data(componentName, recommender)
        val built = listOf(Component())
        every {
            productCarouselBuilder.buildProductCarousel(
                context = any(),
                data = data,
                batch = any(),
                title = match { it.startsWith("layout.api.stores_like_yours_hub_$copyKey.title") },
                componentName = componentName,
                componentContainerData = null,
                subtitle = match { it.startsWith("layout.api.stores_like_yours_hub_$copyKey.subtitle") },
                variant = Tile.ProductTileVariant.CONDENSED,
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = expectedTileAdaptor),
            )
        } returns built
        assertThat(recommender.convert(context, data, TileBatch.EMPTY)).isSameAs(built)
    }

    private fun data(
        componentName: String,
        recommender: ComponentProducerRecommender<StoresLikeYoursHubProductCarouselData>,
        tokens: List<Token<PRODUCT>> = products,
    ): StoresLikeYoursHubProductCarouselData = StoresLikeYoursHubProductCarouselData(
        recommenderClassName = recommender::class.simpleName,
        recoveryKeys = tokens.map { ProductForEnrichment(token = it) },
        onClickEventName = componentName,
        storeType = "gift shops",
    )
}
