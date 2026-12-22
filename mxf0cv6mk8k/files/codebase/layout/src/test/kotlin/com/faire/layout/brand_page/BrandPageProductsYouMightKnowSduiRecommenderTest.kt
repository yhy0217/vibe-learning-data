package com.faire.layout.brand_page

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
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.ProductsYouMightKnowRecommendationService
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageProductsYouMightKnowSduiRecommenderTest {
    private val productsYouMightKnowRecommendationService =
        mockk<ProductsYouMightKnowRecommendationService>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns null
    }

    private val recommender = BrandPageProductsYouMightKnowSduiRecommender(
        productsYouMightKnowRecommendationService = productsYouMightKnowRecommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        requestInformationProvider = requestInformationProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")
    private val capturedAdaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()

    @Test
    fun `update returns null when service returns no carousel`() {
        val context = compilerContext(session = retailerSession(), createdAtMillis = 1000L)
        every {
            productsYouMightKnowRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = 1000L,
                platformId = "web",
            )
        } returns null

        assertThat(recommender.resolveUpdatedData(context)).isNull()
    }

    @Test
    fun `update returns updated data populated from the shared service`() {
        val context = compilerContext(session = retailerSession(), createdAtMillis = 1000L)
        val carousel = ProductsYouMightKnowRecommendationService.Carousel(
            mainText = "Products you might know",
            onClickEventName = "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX",
            productTokens = productTokens,
        )
        every {
            productsYouMightKnowRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = 1000L,
                platformId = "web",
            )
        } returns carousel

        val data = recommender.resolveUpdatedData(context)!!

        assertThat(data.mainText).isEqualTo("Products you might know")
        assertThat(data.onClickEventName).isEqualTo("web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = updatedData(productTokens.map { ProductForEnrichment(token = it) })

        val components = recommender.convert(compilerContext(session = retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the supplied title and logging`() {
        stubUrlFactory()

        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val productTiles = productTokens.map { token ->
            ProductTileData(product = ProductTileData.Product(token = token.id))
        }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.zip(productTiles).associate { (rpc, tile) ->
            rpc to EnrichedProductTile(productTile = tile, brand = null, quickAddProductTile = null)
        }

        val component = recommender
            .convert(compilerContext(session = retailerSession()), updatedData(products), batch)
            .single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("Products you might know")
        assertThat(component.loggingData?.componentName).isEqualTo("web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.backgroundColor).isNotEqualTo(ColorTokenKey.CORE_BACKGROUND_SECONDARY)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        stubUrlFactory()

        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val tilesByProduct = products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns
            tilesByProduct.entries.reversed().associate { it.key to it.value }

        val component = recommender
            .convert(compilerContext(session = retailerSession()), updatedData(products), batch)
            .single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert keeps the legacy tile shape when the evaluate gate is off`() {
        stubUrlFactory()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(compilerContext(session = retailerSession()), updatedData(products), brandedBatch(products))
            .single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile!!.brand).isNotNull()
        }
    }

    @Test
    fun `convert emits renderable product tiles with per-tile brand info when the evaluate gate is on`() {
        stubUrlFactory()
        enableRenderableTile()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(compilerContext(session = retailerSession()), updatedData(products), brandedBatch(products))
            .single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNotNull()
        }
        assertThat(component.carouselComponent!!.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(capturedAdaptorContexts.map { it.variant }).containsOnly(DISCOVERY_TILE)
    }

    @Test
    fun `convert keeps building LayoutElements on the legacy endpoint path when the evaluate gate is on`() {
        enableRenderableTile()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(products), brandedBatch(products)).single()

        assertThat(component.layoutElement!!.layoutElementData.map { it.leanProductWithBrandTile!!.brand })
            .containsOnly(brand)
        assertThat(capturedAdaptorContexts).isEmpty()
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(products), brandedBatch(products)).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.mainText).isEqualTo("Products you might know")
        assertThat(layoutElement.onClickEventName).isEqualTo("web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX")
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrandPageProductsYouMightKnowSduiRecommender")
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val context = compilerContext(session = retailerSession())
            .setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(products), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips recommendation retrieval when the third carousel is not on the feed page`() {
        val context = feedContext(pageNumber = 1)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = 5_000L))).isNull()
    }

    @Test
    fun `produces retrieves recommendations on the control compiler regardless of feed placement`() {
        val context = compilerContext(session = retailerSession(), createdAtMillis = 1000L)
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageLayoutCompiler>())
            .setPageNumber(1)
            .setPageSize(60)
        stubCarousel()

        assertThat(recommender.produces(context, BrandPageCarouselGate.TemplateOnly)).isEqualTo(expectedUpdatedData())
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces retrieves recommendations when the third carousel is on the feed page`() {
        val context = feedContext(pageNumber = 3)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = 5_000L))).isEqualTo(expectedUpdatedData())
    }

    @ParameterizedTest
    @ValueSource(longs = [0L, 18L])
    @Requirement("BPIS-32")
    fun `produces retrieves recommendations on page 1 when a small or empty catalog stacks the slot there`(
        catalogTotal: Long,
    ) {
        val context = feedContext(pageNumber = 1)
        stubCarousel()

        assertThat(recommender.produces(context, feedGate(catalogTotal = catalogTotal)))
            .isEqualTo(expectedUpdatedData())
    }

    private fun feedContext(pageNumber: Int): LayoutCompilerContext {
        return compilerContext(session = retailerSession(), createdAtMillis = 1000L)
            .setLayoutCompiler(compilerIncludingRecommender<BrandPageFeedLayoutCompiler>())
            .setPageNumber(pageNumber)
            .setPageSize(60)
    }

    private inline fun <reified T : LayoutCompiler<*>> compilerIncludingRecommender(): T = mockk(relaxed = true) {
        every { getPageTemplate(any()) } returns mockk {
            every { orderedRecommenderClassNames(any()) } returns listOf(RECOMMENDER_CLASS_NAME)
        }
    }

    private fun stubCarousel() {
        every {
            productsYouMightKnowRecommendationService.resolveCarousel(
                retailerToken = retailerToken,
                retailerCreatedAtMillis = 1000L,
                platformId = "web",
            )
        } returns ProductsYouMightKnowRecommendationService.Carousel(
            mainText = "Products you might know",
            onClickEventName = "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX",
            productTokens = productTokens,
        )
    }

    private fun expectedUpdatedData(): BrandPageProductsYouMightKnowUpdatedData {
        return updatedData(productTokens.map { ProductForEnrichment(token = it) })
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun brandedBatch(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = rpc.token.id, brandToken = brand.token),
                ),
                brand = brand,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun updatedData(products: List<ProductForEnrichment>): BrandPageProductsYouMightKnowUpdatedData {
        return BrandPageProductsYouMightKnowUpdatedData(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            onClickEventName = "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX",
            mainText = "Products you might know",
            recoveryKeys = products,
        )
    }

    private fun enableRenderableTile() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929,
            )
        } returns renderableTileAdaptor
        every {
            renderableTileAdaptor.adapt(any(), capture(capturedAdaptorContexts))
        } answers {
            RenderableProductTile(
                brandInfo = RenderableProductTileBrandInfoSection(brandToken = brand.token),
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product!!.token),
            )
        }
    }

    private fun compilerContext(
        session: SessionData,
        createdAtMillis: Long? = null,
    ): UnimplementedLayoutCompilerContext {
        val layoutRetailer = createdAtMillis?.let { LayoutRetailer(createdAtMillis = it) }
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailer: LayoutRetailer? = layoutRetailer
        }.apply { setRequestId("test-request") }
    }
}

private const val RECOMMENDER_CLASS_NAME = "BrandPageProductsYouMightKnowSduiRecommender"
