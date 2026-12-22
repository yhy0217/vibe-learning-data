package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.pages.cart.CartListWebCarouselStyle
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeRecommendationService
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeSduiProducerRecommender
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeUpdatedData
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CartPageProductsYouMayLikeSduiProducerRecommenderTest {
    private val recommendationService = mockk<CartPageProductsYouMayLikeRecommendationService>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val recommender = CartPageProductsYouMayLikeSduiProducerRecommender(
        recommendationService = recommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
            ),
        ),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val productTokens = List(5) { Token.generate<PRODUCT>() }
    private val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    init {
        every { context.sessionData } returns mockk<RetailerSessionData>(relaxed = true)
        every { context.layoutCompiler } returns null
        every { requestInformationProvider.getIfInScope() } returns null
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    @Test
    fun `produces returns null when the service resolves no carousel`() {
        every { recommendationService.resolveCarousel(context) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces maps the resolved carousel into updated data`() {
        every { recommendationService.resolveCarousel(context) } returns
            CartPageProductsYouMayLikeRecommendationService.Carousel(
                mainText = "Products you might like",
                onClickEventName = CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
                productTokens = productTokens,
            )

        val data = recommender.produces(context) as CartPageProductsYouMayLikeUpdatedData

        assertThat(data.mainText).isEqualTo("Products you might like")
        assertThat(data.onClickEventName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert on web uses cart-list tile density and zero horizontal margins`() {
        val component = convertRecoveredCarousel(LayoutElement.Platform.WEB)

        assertThat(component.carouselComponent!!.title?.text).isEqualTo("Products you might like")
        assertThat(component.loggingData?.componentName).isEqualTo(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)
        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(CartListWebCarouselStyle.PRODUCT_CAROUSEL.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert on mobile app keeps the standard tile width`() {
        val component = convertRecoveredCarousel(LayoutElement.Platform.APP)

        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
    }

    @Test
    fun `convert adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)

        val component = convertRecoveredCarousel(LayoutElement.Platform.APP)

        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert keeps legacy product tiles when the rest of SDUI gate is off`() {
        val component = convertRecoveredCarousel(LayoutElement.Platform.APP)

        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    private fun convertRecoveredCarousel(platform: LayoutElement.Platform): Component {
        val data = CartPageProductsYouMayLikeUpdatedData(
            recommenderClassName = "CartPageProductsYouMayLikeSduiProducerRecommender",
            onClickEventName = CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
            mainText = "Products you might like",
            recoveryKeys = products,
        )
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = product.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return recommender.convert(compilerContext(platform), data, batch).single()
    }

    private fun compilerContext(platform: LayoutElement.Platform): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setRequestId("test-request")
            setPlatform(platform)
        }
    }
}
