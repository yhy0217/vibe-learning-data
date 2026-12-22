package com.faire.layout.faire_source_checkout_interstitial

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
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS
import com.faire.layout.OnClickEventNames.CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.GRID_COLUMN_SPACING
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.MAX_GRID_TILES
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.MOBILE_NUM_GRID_COLUMNS
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender.Companion.NUM_GRID_COLUMNS
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.recommendations.FaireSourceCheckoutInterstitialRecommendationService
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Component
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GetFaireSourceCheckoutInterstitialRequest
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME = "web$CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID"

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceCheckoutInterstitialProductGridSduiProducerRecommenderTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val faireSourceCheckoutInterstitialRecommendationService =
        mockk<FaireSourceCheckoutInterstitialRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings> {
        every { get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS) } returns 8L
    }
    private val adaptedLeanProductTiles = mutableListOf<ProductTileData>()
    private val adaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private val renderableProductTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor> {
        every { adapt(capture(adaptedLeanProductTiles), capture(adaptorContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }
    }

    private val recommender = FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender(
        faireSourceCheckoutInterstitialRecommendationService = faireSourceCheckoutInterstitialRecommendationService,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            requestInformationProvider = actionScopedRequestInformation,
        ),
        renderableProductTileAdaptor = renderableProductTileAdaptor,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setUp() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    @Test
    fun `produces returns null when the session is not a retailer session`() {
        val session = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(recommender.produces(compilerContext(session = session))).isNull()
    }

    @Test
    fun `produces returns null when the retailer token is missing`() {
        assertThat(recommender.produces(compilerContext(retailerToken = null))).isNull()
    }

    @Test
    fun `produces returns null when the service returns no grid`() {
        every {
            faireSourceCheckoutInterstitialRecommendationService.resolveGrid(
                retailerToken = retailerToken,
                requestId = "layout-request-id",
                checkoutBrandToken = null,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces forwards the retailer and request id to the service`() {
        val products = products(MAX_GRID_TILES)
        every {
            faireSourceCheckoutInterstitialRecommendationService.resolveGrid(
                retailerToken = retailerToken,
                requestId = "layout-request-id",
                checkoutBrandToken = null,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns FaireSourceCheckoutInterstitialRecommendationService.Grid(
            rpcProducts = products.map { it.toProto() },
            onClickEventName = COMPONENT_NAME,
        )

        val data = recommender.produces(compilerContext()) as FaireSourceCheckoutInterstitialProductGridUpdatedData
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.recoveryKeys).containsExactlyElementsOf(products)
    }

    @Test
    fun `produces forwards the checkout brand token from the request to the service`() {
        val checkoutBrandToken = Token.generate<BRAND>()
        every {
            faireSourceCheckoutInterstitialRecommendationService.resolveGrid(
                retailerToken = retailerToken,
                requestId = "layout-request-id",
                checkoutBrandToken = checkoutBrandToken,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns FaireSourceCheckoutInterstitialRecommendationService.Grid(
            rpcProducts = products(MAX_GRID_TILES).map { it.toProto() },
            onClickEventName = COMPONENT_NAME,
        )

        val data = recommender.produces(
            compilerContext(request = GetFaireSourceCheckoutInterstitialRequest(checkoutBrandToken = checkoutBrandToken.id)),
        )

        assertThat(data).isNotNull()
    }

    @Test
    fun `convert strips find similar metadata and applies the responsive column layout without a client clip`() {
        val products = products(NUM_GRID_COLUMNS)

        val component = convert(products, batchResolving(products)).single()
        val grid = component.gridComponent!!

        assertThat(adaptedLeanProductTiles).hasSize(NUM_GRID_COLUMNS)
        assertThat(adaptedLeanProductTiles).allSatisfy { leanProductTile ->
            assertThat(leanProductTile.findSimilarProductsMetadata).isNull()
        }
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(mobileAndAbove).isEqualTo(MOBILE_NUM_GRID_COLUMNS)
            assertThat(tabletAndAbove).isEqualTo(NUM_GRID_COLUMNS)
            assertThat(desktopAndAbove).isEqualTo(NUM_GRID_COLUMNS)
            assertThat(xLargeAndAbove).isEqualTo(NUM_GRID_COLUMNS)
        }
        assertThat(grid.truncationBehaviour!!.none).isNotNull()
        assertThat(grid.style!!.columnSpacing).isEqualTo(GRID_COLUMN_SPACING)
        assertThat(grid.responsiveTruncationBehaviour).isNull()
    }

    @Test
    fun `convert keeps tiles in recovery key order and tags the checkout interstitial container`() {
        val products = products(MAX_GRID_TILES)

        val component = convert(products, batchResolving(products)).single()

        assertThat(tileTokens(component)).containsExactlyElementsOf(products.map { it.token }.map { it.id })
        assertThat(component.loggingData!!.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(
            component.loggingData!!.componentContainerDefinition!!.productContainerDefinition!!.productSurfaceContainer,
        ).isEqualTo(ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID)
    }

    @Test
    fun `convert emits renderable condensed tiles with quick view and no swatches or program labels`() {
        val products = products(NUM_GRID_COLUMNS)

        val component = convert(products, batchResolving(products)).single()

        assertThat(component.gridComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
        assertThat(adaptorContexts).hasSize(NUM_GRID_COLUMNS)
        assertThat(adaptorContexts).allSatisfy { context ->
            assertThat(context.enableQuickViewCta).isTrue()
            assertThat(context.isMobileApp).isFalse()
            assertThat(context.variant).isEqualTo(ProductTileVariant.CONDENSED)
            assertThat(context.includeProgramLabels).isFalse()
            assertThat(context.includeFavourite).isFalse()
        }
    }

    @Test
    fun `convert returns no components when the click event name is missing`() {
        val products = products(NUM_GRID_COLUMNS)
        val data = FaireSourceCheckoutInterstitialProductGridUpdatedData(
            onClickEventName = null,
            recoveryKeys = products,
        )

        assertThat(recommender.convert(compilerContext(), data, batchResolving(products))).isEmpty()
    }

    @Test
    fun `convert returns no components when no tiles resolve`() {
        val products = products(NUM_GRID_COLUMNS)

        assertThat(convert(products, batchResolving(listOf()))).isEmpty()
    }

    @Test
    fun `config hides the grid below one full row of recovery keys and caps it at two rows`() {
        assertThat(recommender.config.minTileOverride).isEqualTo(NUM_GRID_COLUMNS)
        assertThat(recommender.config.maxTileOverride).isEqualTo(MAX_GRID_TILES)
    }

    @Test
    fun `convert drops an incomplete second row so seven tiles render as one full row`() {
        val products = products(7)

        val component = convert(products, batchResolving(products)).single()

        assertThat(tileTokens(component)).containsExactlyElementsOf(products.take(NUM_GRID_COLUMNS).map { it.token }.map { it.id })
    }

    @Test
    fun `convert caps the grid at two full rows`() {
        val products = products(10)

        val component = convert(products, batchResolving(products)).single()

        assertThat(tileTokens(component)).containsExactlyElementsOf(products.take(MAX_GRID_TILES).map { it.token }.map { it.id })
    }

    @Test
    fun `convert counts rows against resolved tiles so unresolved keys do not eat the cap`() {
        val products = products(MAX_GRID_TILES)
        val resolved = products.drop(1)

        val component = convert(products, batchResolving(resolved)).single()

        assertThat(tileTokens(component)).containsExactlyElementsOf(resolved.take(NUM_GRID_COLUMNS).map { it.token }.map { it.id })
    }

    private fun convert(products: List<ProductForEnrichment>, batch: TileBatch): List<Component> {
        val data = FaireSourceCheckoutInterstitialProductGridUpdatedData(
            recommenderClassName = "FaireSourceCheckoutInterstitialProductGridSduiProducerRecommender",
            onClickEventName = COMPONENT_NAME,
            recoveryKeys = products,
        )
        return recommender.convert(compilerContext(), data, batch)
    }

    private fun products(count: Int): List<ProductForEnrichment> = List(count) { ProductForEnrichment(token = Token.generate<PRODUCT>()) }

    private fun tileTokens(component: Component): List<String?> =
        component.gridComponent!!.tiles.map { it.renderableProductTile!!.metadata!!.productToken }

    private fun batchResolving(resolvable: List<ProductForEnrichment>): TileBatch {
        val tilesByProduct = resolvable.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = rpc.token.id),
                    findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
                ),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return mockk {
            every { isEmpty() } returns false
            every { recoverProductTiles(any()) } answers {
                firstArg<List<ProductForEnrichment>>().mapNotNull { rpc -> tilesByProduct[rpc]?.let { rpc to it } }.toMap()
            }
        }
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun compilerContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
        session: SessionData = retailerSession(),
        request: GetFaireSourceCheckoutInterstitialRequest = GetFaireSourceCheckoutInterstitialRequest(),
    ): UnimplementedLayoutCompilerContext = object : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData = session
        override val retailerTokenOptional = retailerToken
        override val requestInformation: RequestInformation = mockk {
            every { platformId } returns "web"
        }

        init {
            setRequest(request)
            setRequestId("layout-request-id")
        }
    }
}
