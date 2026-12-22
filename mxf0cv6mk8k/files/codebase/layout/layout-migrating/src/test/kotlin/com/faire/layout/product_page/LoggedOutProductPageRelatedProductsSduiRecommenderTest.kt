package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedOutRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_PDP_261215
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.PRODUCT_PAGE
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Spacing
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_PAGE_SIMILAR_PRODUCTS
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val PLATFORM_ID = "web"
private const val COMPONENT_NAME = "$PLATFORM_ID$LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL"
private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "related_products_candidate_set"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LoggedOutProductPageRelatedProductsSduiRecommenderTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val settings = mockk<Settings>()
    private val recommendationService = mockk<LoggedOutProductPageRelatedProductsRecommendationService>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private val recommender = LoggedOutProductPageRelatedProductsSduiRecommender(
        settings = settings,
        relatedProductsRecommendationService = recommendationService,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val productTokens = List(5) { Token.generate<PRODUCT>() }
    private val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")

    init {
        every { requestInformationProvider.getIfInScope() } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        stubRenderableTileAdaptor(adaptor = null)
    }

    @Test
    fun `produces returns null when the migration setting is off`() {
        stubMigration(enabled = false)
        stubCarousel()

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces returns null when the shared service finds no carousel`() {
        stubMigration(enabled = true)
        every { recommendationService.resolveCarousel(any<LayoutCompilerContext>()) } returns null

        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `produces carries the shared service's products, candidate set and click event name`() {
        stubMigration(enabled = true)
        stubCarousel()

        val data = recommender.produces(compilerContext()) as LoggedOutProductPageRelatedProductsSduiData

        assertThat(data.recommenderClassName).isEqualTo("LoggedOutProductPageRelatedProductsSduiRecommender")
        assertThat(data.mainText).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
        assertThat(data.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_PAGE_HEADER_CAROUSEL)
        assertThat(data.placement).isEqualTo(ABOVE_TITLE)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
        assertThat(data.recoveryKeys.map { it.postSlottingCandidateSetId }).containsOnly(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `produces skips rpc products with a null token`() {
        stubMigration(enabled = true)
        every { recommendationService.resolveCarousel(any<LayoutCompilerContext>()) } returns
            LoggedOutProductPageRelatedProductsRecommendationService.Carousel(
                mainText = CAROUSEL_TITLE_STRING_KEY,
                onClickEventName = COMPONENT_NAME,
                productTokens = productTokens.map { it.id },
                rpcProducts = productTokens.map { RpcProduct(token = it.id, productCandidateId = "imp-${it.id}") } +
                    RpcProduct(token = null, productCandidateId = "orphan-candidate"),
                postSlottingCandidateSetId = null,
            )

        val data = recommender.produces(compilerContext()) as LoggedOutProductPageRelatedProductsSduiData

        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered from the batch`() {
        val components = recommender.convert(compilerContext(), carouselData(products()), TileBatch.EMPTY)

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert wraps recovered tiles in a CarouselComponent with the product-page chrome`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.carouselComponent!!.title?.text).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
        assertThat(component.loggingData?.componentName).isEqualTo(COMPONENT_NAME)
        assertThat(component.carouselComponent!!.tiles).hasSize(productTokens.size)
        assertThat(component.carouselComponent!!.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        with(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!) {
            assertThat(mobileAndAbove).isEqualTo(2.25f)
            assertThat(tabletAndAbove).isEqualTo(4.25f)
            assertThat(desktopAndAbove).isEqualTo(5f)
            assertThat(xLargeAndAbove).isNull()
        }
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert renders edge-to-edge content-sized tiles on the mobile app`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(platform = LayoutElement.Platform.APP, isMobileAppSession = true),
            carouselData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `convert builds the legacy carousel element on the LayoutElement endpoint path`() {
        val products = products()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), batchRecovering(products)).single()

        assertThat(component.carouselComponent).isNull()
        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(PRODUCT_PAGE_HEADER_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(ABOVE_TITLE)
        assertThat(layoutElement.displayPage).isEqualTo(PRODUCT_PAGE)
        assertThat(layoutElement.mainText).isEqualTo(CAROUSEL_TITLE_STRING_KEY)
        assertThat(layoutElement.onClickEventName).isEqualTo(COMPONENT_NAME)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.rpcProducts).containsExactlyElementsOf(products.map { it.toProto() })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.brand }).containsOnly(brand)
    }

    @Test
    fun `convert leaves element logging data to the converter on the LayoutElement endpoint path`() {
        val products = products()
        val context = compilerContext().setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, carouselData(products), batchRecovering(products)).single()

        assertThat(component.layoutElement!!.loggingData).isNull()
    }

    @Test
    fun `convert reports the similar-products container on the native SDUI path`() {
        stubUrlFactory()
        val products = products()

        val component = recommender.convert(
            compilerContext(),
            carouselData(products),
            batchRecovering(products),
        ).single()

        assertThat(component.loggingData?.componentContainerDefinition).isEqualTo(
            ComponentContainerDefinition(
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = PRODUCT_PAGE_SIMILAR_PRODUCTS,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )
    }

    @Test
    fun `convert keeps legacy productWithBrandInfoTile when the logged-out renderable setting is off`() {
        stubUrlFactory()
        val products = products()

        val tiles = recommender.convert(compilerContext(), carouselData(products), batchRecovering(products))
            .single().carouselComponent!!.tiles

        assertThat(tiles.map { it.renderableProductTile }).containsOnlyNulls()
        assertThat(tiles.map { it.productWithBrandInfoTile?.product?.product?.token })
            .containsExactlyElementsOf(productTokens.map { it.id })
    }

    @Test
    fun `convert emits renderableProductTile when the logged-out renderable setting is on`() {
        stubUrlFactory()
        val products = products()
        val adaptor = mockk<LoggedOutRenderableProductTileAdaptor> {
            every { adapt(any(), any()) } answers {
                RenderableProductTile(
                    metadata = RenderableProductTileMetadata(
                        productToken = firstArg<ProductTileData>().product!!.token,
                    ),
                )
            }
        }
        stubRenderableTileAdaptor(adaptor = adaptor)

        val tiles = recommender.convert(compilerContext(), carouselData(products), batchRecovering(products))
            .single().carouselComponent!!.tiles

        assertThat(tiles.map { it.renderableProductTile?.metadata?.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(tiles.map { it.productWithBrandInfoTile }).containsOnlyNulls()
        assertThat(tiles.map { it.productTile }).containsOnlyNulls()
    }

    private fun stubRenderableTileAdaptor(adaptor: LoggedOutRenderableProductTileAdaptor?) {
        every {
            renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(
                sessionData = match { it.isLoggedOut },
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_PDP_261215,
            )
        } returns adaptor
    }

    private fun stubMigration(enabled: Boolean) {
        every { settings.get(any<SessionData>(), MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022) } returns enabled
    }

    private fun stubCarousel() {
        every { recommendationService.resolveCarousel(any<LayoutCompilerContext>()) } returns
            LoggedOutProductPageRelatedProductsRecommendationService.Carousel(
                mainText = CAROUSEL_TITLE_STRING_KEY,
                onClickEventName = COMPONENT_NAME,
                productTokens = productTokens.map { it.id },
                rpcProducts = productTokens.map { RpcProduct(token = it.id, productCandidateId = "imp-${it.id}") },
                postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
            )
    }

    private fun stubUrlFactory() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun products(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun carouselData(
        recoveryKeys: List<ProductForEnrichment>,
    ): LoggedOutProductPageRelatedProductsSduiData = LoggedOutProductPageRelatedProductsSduiData(
        recommenderClassName = "LoggedOutProductPageRelatedProductsSduiRecommender",
        mainText = CAROUSEL_TITLE_STRING_KEY,
        onClickEventName = COMPONENT_NAME,
        recoveryKeys = recoveryKeys,
    )

    private fun batchRecovering(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(
                        token = product.token.id,
                        brandToken = brand.token,
                    ),
                ),
                brand = brand,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun compilerContext(
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
        isMobileAppSession: Boolean = false,
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = mockk(relaxed = true) {
                every { isLoggedOut } returns true
            }
            override val requestInformation: RequestInformation = mockk {
                every { platformId } returns PLATFORM_ID
                every { isMobileApp } returns isMobileAppSession
            }
        }.apply {
            setRequestId("test-request")
            setDisplayPage(PRODUCT_PAGE)
            setPlatform(platform)
        }
    }
}
