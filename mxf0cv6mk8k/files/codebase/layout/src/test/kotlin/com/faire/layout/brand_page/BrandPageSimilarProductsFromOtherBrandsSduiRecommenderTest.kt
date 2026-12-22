package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.BrandPageSimilarProductsFromOtherBrandsSduiRecommender.Companion.MAX_NUM_RESULTS
import com.faire.layout.brand_page.BrandPageSimilarProductsFromOtherBrandsSduiRecommender.Companion.TITLE_STRING_KEY
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LayoutElement.DisplayPage.BRAND_PAGE
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.LOGGED_OUT_BRAND_PAGE_SPOB
import com.faire.proto.data.Spacing
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.search.SearchRecommendedProductsClient
import com.faire.seo.schema.FeaturedProductTokenDataCRUDService
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.logging.ProductSurfaceContainer.LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL as LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER

private const val REQUEST_ID = "req-logged-out-brand-page"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class BrandPageSimilarProductsFromOtherBrandsSduiRecommenderTest {
    private val featuredProductTokenDataCRUDService = mockk<FeaturedProductTokenDataCRUDService>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val stringTranslator = mockk<StringTranslator>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    private val recommender = BrandPageSimilarProductsFromOtherBrandsSduiRecommender(
        featuredProductTokenDataCRUDService = featuredProductTokenDataCRUDService,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        stringTranslator = stringTranslator,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
    )

    private val brandToken = Token.generate<BRAND>()
    private val featuredTokens = List(3) { Token.generate<PRODUCT>() }
    private val productTokens = List(5) { Token.generate<PRODUCT>() }
    private val recommendedProducts = productTokens.map { ProductForEnrichment(token = it) }

    @Test
    fun `update returns null when the session is logged in`() {
        stubFeaturedProducts()

        assertThat(recommender.resolveUpdatedData(compilerContext(session = loggedInSession()))).isNull()
    }

    @Test
    fun `update returns null when the featured product cache is empty`() {
        every { featuredProductTokenDataCRUDService.get(listOf(brandToken)) } returns mapOf()

        assertThat(recommender.resolveUpdatedData(compilerContext(session = loggedOutSession()))).isNull()
    }

    @Test
    fun `update returns null when similar products are below the minimum`() {
        stubFeaturedProducts()
        stubSimilarProducts(List(4) { ProductForEnrichment(token = Token.generate<PRODUCT>()) })

        assertThat(recommender.resolveUpdatedData(compilerContext(session = loggedOutSession()))).isNull()
    }

    @Test
    fun `update returns similar products for a logged-out brand page`() {
        stubFeaturedProducts()
        stubSimilarProducts(recommendedProducts)
        every { stringTranslator.get(TITLE_STRING_KEY) } returns "Similar products"

        val data = recommender.resolveUpdatedData(compilerContext(session = loggedOutSession()))!!

        assertThat(data.mainText).isEqualTo("Similar products")
        assertThat(data.onClickEventName).isEqualTo(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)
        assertThat(data.recoveryKeys).containsExactlyElementsOf(recommendedProducts)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val data = updatedData()

        val components = recommender.convert(compilerContext(), data, TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the supplied title and logging`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

        val products = productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }
        val productTiles = productTokens.map { token ->
            ProductTileData(product = ProductTileData.Product(token = token.id))
        }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.zip(productTiles).associate { (rpc, tile) ->
            rpc to EnrichedProductTile(productTile = tile, brand = null, quickAddProductTile = null)
        }

        val component = recommender.convert(compilerContext(), updatedData(products), batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text).isEqualTo("Similar products")
        assertThat(component.loggingData?.componentName).isEqualTo(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()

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

        val component = recommender.convert(compilerContext(), updatedData(products), batch).single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")
        val tilesByProduct = products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = brand,
                quickAddProductTile = null,
            )
        }
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(products) } returns tilesByProduct

        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(products), batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(BOTTOM)
        assertThat(layoutElement.displayPage).isEqualTo(BRAND_PAGE)
        assertThat(layoutElement.mainText).isEqualTo("Similar products")
        assertThat(layoutElement.onClickEventName).isEqualTo(LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL)
        assertThat(layoutElement.recommenderClassName)
            .isEqualTo("BrandPageSimilarProductsFromOtherBrandsSduiRecommender")
        assertThat(layoutElement.loggingData?.componentContainerDefinition)
            .isEqualTo(
                ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER,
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

    private fun stubFeaturedProducts() {
        every {
            featuredProductTokenDataCRUDService.get(listOf(brandToken))
        } returns mapOf(brandToken to featuredTokens)
    }

    private fun stubSimilarProducts(products: List<ProductForEnrichment>) {
        every {
            searchRecommendedProductsClient.getMoreLikeTheseProducts(
                retailerToken = null,
                anchorProductTokens = featuredTokens.map { it.id },
                excludedBrandToken = brandToken.id,
                requestId = REQUEST_ID,
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = MAX_NUM_RESULTS.toLong()),
                surface = LOGGED_OUT_BRAND_PAGE_SPOB,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL_CONTAINER,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns SearchRecommendedProductsClient.ProductRecommendationResponse(
            requestId = REQUEST_ID,
            rpcProducts = products.map { it.toProto() },
        )
    }

    private fun loggedOutSession(): SessionData {
        val session = mockk<SessionData>(relaxed = true)
        every { session.isLoggedOut } returns true
        return session
    }

    private fun loggedInSession(): SessionData {
        val session = mockk<SessionData>(relaxed = true)
        every { session.isLoggedOut } returns false
        return session
    }

    private fun updatedData(
        products: List<ProductForEnrichment> = productTokens.map { ProductForEnrichment(token = it) },
    ): BrandPageSimilarProductsFromOtherBrandsUpdatedData {
        return BrandPageSimilarProductsFromOtherBrandsUpdatedData(
            recommenderClassName = "BrandPageSimilarProductsFromOtherBrandsSduiRecommender",
            onClickEventName = LOGGED_OUT_BRAND_PAGE_SIMILAR_PRODUCTS_CAROUSEL,
            mainText = "Similar products",
            recoveryKeys = products,
        )
    }

    private fun defaultSession(): SessionData {
        val session = mockk<SessionData>(relaxed = true)
        every { session.userToken } returns null
        return session
    }

    @Test
    @Requirement("BPIS-32")
    fun `produces skips retrieval when the third slot is not on the feed page`() {
        stubFeaturedProducts()
        stubSimilarProducts(recommendedProducts)
        every { stringTranslator.get(TITLE_STRING_KEY) } returns "Similar products"
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true) {
            every { getPageTemplate(any()) } returns mockk {
                every { orderedRecommenderClassNames(any()) } returns
                    listOf("BrandPageSimilarProductsFromOtherBrandsSduiRecommender")
            }
        }
        val context = compilerContext(session = loggedOutSession())
            .setLayoutCompiler(feedCompiler)
            .setPageNumber(1)
            .setPageSize(60)
        val gate = feedGate(catalogTotal = 5_000L)

        assertThat(recommender.produces(context, gate)).isNull()
    }

    private fun compilerContext(session: SessionData = defaultSession()): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setRequestId(REQUEST_ID)
            setDisplayPage(BRAND_PAGE)
            setIdentifier(brandToken.id)
        }
    }
}
