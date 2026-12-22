package com.faire.layout.category_page

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.category_page.global_layout_recommenders.ApparelNewProductCarousel
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductCarouselResolver
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductDataV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageNewApparelProductLayoutSduiRecommenderV2
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageVisualNavigationRecommender
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.recommendations.sdui.RecommenderProductTileTestFactory
import com.faire.layout.recommendations.sdui.RenderableProductTileAdaptorResolverMock
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentPlatform
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderSeed
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageNewApparelProductLayoutSduiRecommenderV2Test {
    private val carouselResolver = mockk<CategoryPageNewApparelProductCarouselResolver>()
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolverMock =
        RenderableProductTileAdaptorResolverMock(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005)

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    private val recommender = CategoryPageNewApparelProductLayoutSduiRecommenderV2(
        carouselResolver = carouselResolver,
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        stringTranslator = stringTranslator,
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
    private val pathIdentifier = "women|apparel_2|outerwear"
    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    @Test
    fun `generate builds one data entry per resolved carousel`() {
        every {
            carouselResolver.resolveCarousels(
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_APPAREL_NEW_PRODUCTS_CAROUSEL,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns listOf(
            ApparelNewProductCarousel(categoryPathIdentifier = pathIdentifier, productTokens = productTokens),
            ApparelNewProductCarousel(categoryPathIdentifier = "women|apparel_2|dresses", productTokens = productTokens),
        )

        val data = recommender.generate(mockk<LayoutCalculatorContext>(relaxed = true))

        assertThat(data).hasSize(2)
        with(data.first()) {
            assertThat(recommenderClassName).isEqualTo("CategoryPageNewApparelProductLayoutSduiRecommenderV2")
            assertThat(categoryPageIdentifier).isEqualTo(pathIdentifier)
            assertThat(secondaryIdentifier).isEqualTo(pathIdentifier)
            assertThat(onClickEventName).isEqualTo(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
            assertThat(type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
            assertThat(platform).isEqualTo(ComponentPlatform.WEB)
            assertThat(recoveryKeys.mapNotNull { it.token }).containsExactlyElementsOf(productTokens.map { it.id }.map { it.toToken() })
        }
    }

    @Test
    fun `update returns null when there is no retailer session`() {
        val loggedOutSession = mockk<SessionData>(relaxed = true)
        every { loggedOutSession.retailerToken } returns null
        val context = compilerContext(session = loggedOutSession)

        assertThat(recommender.update(context, storedData())).isNull()
    }

    @Test
    fun `update returns null when a promotional event is active`() {
        val context = compilerContext(session = retailerSession())
        every { nextOrActivePromotionalEventFetcher.isEventActive(retailerToken) } returns true

        assertThat(recommender.update(context, storedData())).isNull()
    }

    @Test
    fun `update returns null when the category cannot be resolved`() {
        val context = compilerContext(session = retailerSession(), categoryTree = emptyCategoryTree())
        every { nextOrActivePromotionalEventFetcher.isEventActive(retailerToken) } returns false

        assertThat(recommender.update(context, storedData())).isNull()
    }

    @Test
    fun `update returns the data unchanged when the category resolves`() {
        val categoryTree = categoryTreeWith(Category(name = "Outerwear 2", pathIdentifier = pathIdentifier))
        val context = compilerContext(session = retailerSession(), categoryTree = categoryTree)
        every { nextOrActivePromotionalEventFetcher.isEventActive(retailerToken) } returns false

        val data = recommender.update(context, storedData())

        assertThat(data).isEqualTo(storedData())
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        stubTitleTranslation()

        val components = recommender.convert(
            categoryContext(),
            updatedData(),
            TileBatch.EMPTY,
        )

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a category-page styled CarouselComponent`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        stubTitleTranslation()

        val products = productTokens.map { ProductForEnrichment(token = it.id.toToken(), impressionId = "imp-${it.id}") }
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }

        val component = recommender.convert(
            categoryContext(),
            updatedData(recoveryKeys = products),
            batch,
        ).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.title?.text)
            .isEqualTo("New Products in Outerwear 2")
        assertThat(component.loggingData?.componentName).isEqualTo(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        // Category-page carousels use XL tablet / XXL desktop horizontal margins (vs XXL/XXL elsewhere).
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)
    }

    @Test
    fun `convert preserves recovery-key order regardless of recovered-map iteration order`() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
        stubTitleTranslation()

        val products = productTokens.map { ProductForEnrichment(token = it.id.toToken(), impressionId = "imp-${it.id}") }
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

        val component = recommender.convert(
            categoryContext(),
            updatedData(recoveryKeys = products),
            batch,
        ).single()

        val renderedTokens = component.carouselComponent!!.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
        assertThat(renderedTokens).containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        stubTitleTranslation()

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

        val context = categoryContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(recoveryKeys = products), batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(LayoutElement.Placement.BELOW_BREADCRUMB)
        assertThat(layoutElement.platform).isEqualTo(LayoutElement.Platform.WEB_MOBILE)
        assertThat(layoutElement.categoryPageIdentifier).isEqualTo(pathIdentifier)
        assertThat(layoutElement.retailerIdentifier).isEqualTo(LayoutElementIdentifier.ALL)
        assertThat(layoutElement.mainText).isEqualTo("New Products in Outerwear 2")
        assertThat(layoutElement.onClickEventName).isEqualTo(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
        assertThat(layoutElement.recommenderClassName).isEqualTo("CategoryPageNewApparelProductLayoutSduiRecommenderV2")
        assertThat(layoutElement.loggingData?.componentContainerDefinition).isNotNull()
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        stubTitleTranslation()

        val context = categoryContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(), TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    @Test
    fun `convert keeps the legacy tile shape when the category renderable tile gate is off`() {
        RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
        stubTitleTranslation()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(
                categoryContext(),
                updatedData(products),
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
        stubTitleTranslation()
        renderableTileAdaptorResolverMock.enable()
        val products = productTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(
                categoryContext(),
                updatedData(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        RecommenderProductTileTestFactory.assertTilesAreRenderableWithLoggingDataInProductTokenOrder(
            tiles = component.carouselComponent!!.tiles,
            expectedProductTokens = productTokens.map { it.id },
        )
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts.map { it.variant })
            .containsOnly(DISCOVERY_TILE)
        assertThat(component.loggingData?.componentName).isEqualTo(APPAREL_NEW_PRODUCTS_CAROUSEL_ON_CLICK_EVENT_NAME)
    }

    @Test
    fun `convert does not read the category renderable tile gate on the legacy endpoint path`() {
        stubTitleTranslation()
        renderableTileAdaptorResolverMock.enable()
        val context = categoryContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, updatedData(), TileBatch.EMPTY).single()

        assertThat(component.layoutElement).isNotNull()
        renderableTileAdaptorResolverMock.verifyGateNeverRead()
    }

    @Test
    fun `finalAdjustment keeps the carousel when no conflicting sibling is present`() {
        val data = updatedData()
        val sibling = RecommenderSeed(recommenderClassName = "SomeNonTopPlacementRecommender")

        assertThat(recommender.finalAdjustment(compilerContext(session = retailerSession()), data, listOf(data, sibling)))
            .isEqualTo(data)
    }

    @Test
    fun `finalAdjustment suppresses the carousel when a conflicting sibling is present`() {
        val data = updatedData()
        val sibling = RecommenderSeed(
            recommenderClassName = CategoryPageVisualNavigationRecommender::class.java.simpleName,
        )

        assertThat(recommender.finalAdjustment(compilerContext(session = retailerSession()), data, listOf(data, sibling)))
            .isNull()
    }

    @Test
    fun `finalAdjustment suppresses the carousel when a sibling has a showroom layout type`() {
        val data = updatedData()
        val showroom = object : RecommenderData {
            override val identifier: String? = null
            override val recommenderClassName: String? = "SomeUnlistedRecommender"
            override val onClickEventName: String? = null
            override val type: ComponentType? = ComponentType.MID_PRICE_POINT_PLUS_PAGE_TITLE
        }

        assertThat(recommender.finalAdjustment(compilerContext(session = retailerSession()), data, listOf(data, showroom)))
            .isNull()
    }

    private fun storedData(): CategoryPageNewApparelProductDataV2 = CategoryPageNewApparelProductDataV2(
        recommenderClassName = "CategoryPageNewApparelProductLayoutSduiRecommenderV2",
        categoryPageIdentifier = pathIdentifier,
        recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
    )

    private fun updatedData(
        recoveryKeys: List<ProductForEnrichment> = productTokens.map { ProductForEnrichment(token = it) },
    ): CategoryPageNewApparelProductDataV2 = CategoryPageNewApparelProductDataV2(
        recommenderClassName = "CategoryPageNewApparelProductLayoutSduiRecommenderV2",
        categoryPageIdentifier = pathIdentifier,
        recoveryKeys = recoveryKeys,
    )

    // convert() resolves the localized carousel title from the request's category tree, so provide
    // a context whose tree contains the carousel's category.
    private fun categoryContext(): UnimplementedLayoutCompilerContext = compilerContext(
        session = retailerSession(),
        categoryTree = categoryTreeWith(Category(name = "Outerwear 2", pathIdentifier = pathIdentifier)),
    )

    private fun stubTitleTranslation() {
        every {
            stringTranslator.get("layout.category_page_new_apparel_products.title", "Outerwear 2")
        } returns "New Products in Outerwear 2"
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun emptyCategoryTree(): CategoryTree = CategoryTree(
        localeKey = ENGLISH,
        generalCategories = listOf(),
        personalizedCategoriesProvider = { listOf() },
        name = "test",
    )

    private fun categoryTreeWith(category: Category): CategoryTree = CategoryTree(
        localeKey = ENGLISH,
        generalCategories = listOf(category),
        personalizedCategoriesProvider = { listOf() },
        name = "test",
    )

    private fun compilerContext(
        session: SessionData,
        categoryTree: CategoryTree = emptyCategoryTree(),
    ): UnimplementedLayoutCompilerContext {
        val tree = categoryTree
        val token = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = token
            override val categoryTree: CategoryTree = tree
        }.apply { setRequestId("test-request") }
    }
}
