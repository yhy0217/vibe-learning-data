package com.faire.layout.category_page

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SAMPLE_BRANDS
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesProductResolver
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesSduiRecommenderV2
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesSduiUpdatedDataV2
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.recommendations.sdui.RecommenderProductTileTestFactory
import com.faire.layout.recommendations.sdui.RenderableProductTileAdaptorResolverMock
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.samples.BuyFromSamplesUpdatableElementRecommenderHelper
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_BUY_FROM_SAMPLES_CAROUSEL
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "food_and_beverage"

@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageBuyFromSamplesSduiRecommenderV2Test {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val categoryTreeService = mockk<CategoryTreeService>()
    private val productResolver = mockk<CategoryPageBuyFromSamplesProductResolver>()
    private val buyFromSamplesUpdatableElementRecommenderHelper =
        mockk<BuyFromSamplesUpdatableElementRecommenderHelper>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolverMock =
        RenderableProductTileAdaptorResolverMock(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005)

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    private val recommender = CategoryPageBuyFromSamplesSduiRecommenderV2(
        layoutEntitiesProvider = layoutEntitiesProvider,
        categoryTreeService = categoryTreeService,
        productResolver = productResolver,
        buyFromSamplesUpdatableElementRecommenderHelper = buyFromSamplesUpdatableElementRecommenderHelper,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolverMock.resolver,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = brand,
                quickAddProductTile = null,
            )
        }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data(products), batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BELOW_BREADCRUMB)
        assertThat(layoutElement.displayPage).isEqualTo(CATEGORY_PAGE)
        assertThat(layoutElement.categoryPageIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(layoutElement.platform).isEqualTo(WEB)
        assertThat(layoutElement.priority).isEqualTo(SAMPLE_BRANDS)
        assertThat(layoutElement.retailerIdentifier).isEqualTo(retailerToken.id)
        assertThat(layoutElement.mainText).isEqualTo("Buy from your samples")
        assertThat(layoutElement.descriptionText).isEqualTo("Sampled products you loved")
        assertThat(layoutElement.onClickEventName).isEqualTo(CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL)
        assertThat(layoutElement.recommenderClassName).isEqualTo("CategoryPageBuyFromSamplesSduiRecommenderV2")
        assertThat(layoutElement.loggingData?.componentContainerDefinition)
            .isEqualTo(
                ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = CATEGORY_PRODUCT_RESULTS_BUY_FROM_SAMPLES_CAROUSEL,
                        productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            )
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data(products), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    fun `convert keeps the legacy tile shape when the category renderable tile gate is off`() {
        RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(
                compilerContext(),
                data(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        RecommenderProductTileTestFactory.assertTileCountWithNoRenderableProductTiles(
            tiles = component.carouselComponent!!.tiles,
            expectedTileCount = productTokens.size,
        )
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts).isEmpty()
    }

    @Test
    fun `convert emits renderable product tiles with logging data when the category renderable tile gate is on`() {
        RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
        renderableTileAdaptorResolverMock.enable()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(
                compilerContext(),
                data(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        RecommenderProductTileTestFactory.assertTilesAreRenderableWithLoggingDataInProductTokenOrder(
            tiles = component.carouselComponent!!.tiles,
            expectedProductTokens = productTokens.map { it.id },
        )
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts.map { it.variant })
            .containsOnly(DISCOVERY_TILE)
        assertThat(component.carouselComponent!!.title?.text).isEqualTo("Buy from your samples")
    }

    @Test
    fun `convert keeps the buy-from-samples component name when the category renderable tile gate is on`() {
        RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
        renderableTileAdaptorResolverMock.enable()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(
                compilerContext(),
                data(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        assertThat(component.loggingData?.componentName).isEqualTo(CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL)
    }

    @Test
    fun `convert does not read the category renderable tile gate on the legacy endpoint path`() {
        renderableTileAdaptorResolverMock.enable()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, data(products), TileBatch.EMPTY).single()

        assertThat(component.layoutElement).isNotNull()
        renderableTileAdaptorResolverMock.verifyGateNeverRead()
    }

    private fun data(products: List<ProductForEnrichment>): CategoryPageBuyFromSamplesSduiUpdatedDataV2 {
        return CategoryPageBuyFromSamplesSduiUpdatedDataV2(
            recommenderClassName = "CategoryPageBuyFromSamplesSduiRecommenderV2",
            onClickEventName = CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL,
            secondaryIdentifier = PATH_IDENTIFIER,
            recoveryKeys = products,
            mainText = "Buy from your samples",
            descriptionText = "Sampled products you loved",
        )
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        val contextRetailerToken = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }.apply {
            setRequestId("test-request")
            setDisplayPage(CATEGORY_PAGE)
            setPlatform(WEB)
        }
    }
}
