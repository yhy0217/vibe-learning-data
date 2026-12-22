package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.TileBatch
import com.faire.localization.NoopStringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_COUNT = 3

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class CartDetailsPageReorderSduiProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandToken: Token<BRAND> = Token.generate()

    private val recommender = CartDetailsPageReorderSduiProducerRecommender(
        settings = settings,
        stringTranslator = NoopStringTranslator(),
        cartReorderFetchService = mockk(),
        rankerApplierFactory = mockk(),
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
            ),
        ),
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        shouldShowVerticalImageChecker = mockk(),
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    @BeforeEach
    fun setUp() {
        every { requestInformationProvider.getIfInScope() } returns null
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
    }

    @Test
    fun `convert - adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)

        val component = convertRecoveredCarousel()

        assertThat(component.carouselComponent!!.tiles).hasSize(PRODUCT_COUNT).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert - keeps legacy product tiles when the rest of SDUI gate is off`() {
        val component = convertRecoveredCarousel()

        assertThat(component.carouselComponent!!.tiles).hasSize(PRODUCT_COUNT).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile ?: tile.productTile).isNotNull()
        }
    }

    private fun convertRecoveredCarousel(): Component {
        val products = List(PRODUCT_COUNT) {
            ProductForEnrichment(token = Token.generate<PRODUCT>(), impressionId = "cand-$it")
        }
        val data = CartDetailsPageReorderSduiData(
            recommenderClassName = recommender.getRecommenderClassName(),
            onClickEventName = CHECKOUT_BRAND_REORDER_PRODUCTS,
            recoveryKeys = products,
            brandPagePath = "/brand/${brandToken.id}?reorder=true&scrollToGrid=true",
            mainText = "Reorder",
            ctaText = "Shop all",
            showVerticalImagery = null,
        )
        return recommender.convert(compilerContext(), data, batchResolving(products)).single()
    }

    private fun batchResolving(products: List<ProductForEnrichment>): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = products.associate { rpc ->
                rpc.impressionId!! to LeanProductTile(product = LeanProductTile.LeanProduct(token = rpc.token.id))
            },
            leanProductTileBrands = mapOf(),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val sessionDataStub = mockk<SessionData>()
        every { sessionDataStub.retailerToken } returns retailerToken
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = sessionDataStub
        }
        context.setRequestId("test-request-id")
        context.setIdentifier(CartDetailsLayoutCompiler.buildIdentifier(retailerToken, brandToken))
        return context
    }
}
