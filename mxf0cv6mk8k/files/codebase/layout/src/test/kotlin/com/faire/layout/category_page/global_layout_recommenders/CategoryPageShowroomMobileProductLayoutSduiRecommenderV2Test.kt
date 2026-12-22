package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SHOWROOM_MPP_PRODUCT_BANNER
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.recommendations.sdui.RecommenderProductTileTestFactory
import com.faire.layout.recommendations.sdui.RenderableProductTileAdaptorResolverMock
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LeanProductTile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_SHOWROOM_MOBILE_PRODUCT_BANNER
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "women|apparel_2|outerwear"
private const val RAW_MAIN_TEXT = "[%%showroom.app_shop_showroom_products_banner.main_text%%]"
private const val RAW_CTA_TEXT = "[%%showroom.app_shop_showroom_products_banner.cta_text%%]"
private const val CTA_LINK = "/showroom"

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageShowroomMobileProductLayoutSduiRecommenderV2Test {
    private val categoryTreeService = mockk<CategoryTreeService>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
    private val bannerFetcher = mockk<CategoryPageShowroomMobileProductBannerFetcher>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolverMock =
        RenderableProductTileAdaptorResolverMock(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005)

    init {
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { layoutElementTranslator.translateSingleString(RAW_MAIN_TEXT) } returns "Fresh from the showroom"
        every { layoutElementTranslator.translateSingleString(RAW_CTA_TEXT) } returns "Shop the showroom"
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
    }

    private val recommender = CategoryPageShowroomMobileProductLayoutSduiRecommenderV2(
        categoryTreeService = categoryTreeService,
        layoutElementTranslator = layoutElementTranslator,
        bannerFetcher = bannerFetcher,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        actionScopedRequestInformation = actionScopedRequestInformation,
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        renderableTileAdaptorResolver = renderableTileAdaptorResolverMock.resolver,
        stringTranslator = stringTranslator,
    )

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
        assertThat(layoutElement.placement).isNull()
        assertThat(layoutElement.displayPage).isEqualTo(CATEGORY_PAGE)
        assertThat(layoutElement.categoryPageIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(layoutElement.platform).isEqualTo(APP)
        assertThat(layoutElement.priority).isEqualTo(SHOWROOM_MPP_PRODUCT_BANNER)
        assertThat(layoutElement.retailerIdentifier).isEqualTo(LayoutElementIdentifier.ALL)
        // The persisted deferred translator keys are resolved to the request locale at convert time.
        assertThat(layoutElement.mainText).isEqualTo("Fresh from the showroom")
        assertThat(layoutElement.ctaText).isEqualTo("Shop the showroom")
        assertThat(layoutElement.ctaLink).isEqualTo(CTA_LINK)
        assertThat(layoutElement.onClickEventName).isEqualTo(SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME)
        assertThat(layoutElement.recommenderClassName)
            .isEqualTo("CategoryPageShowroomMobileProductLayoutSduiRecommenderV2")
        // The logging container definition derives from the GLOBAL_ event name, matching the legacy
        // element (stamped at generation time, before update() swaps the onClickEventName).
        assertThat(layoutElement.loggingData?.componentContainerDefinition)
            .isEqualTo(
                ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = CATEGORY_PRODUCT_RESULTS_SHOWROOM_MOBILE_PRODUCT_BANNER,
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
    fun `convert keeps the legacy tile shape on the app when the category renderable tile gate is off`() {
        stubMobileAppRequest()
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
    fun `convert emits renderable product tiles with logging data on the app when the category renderable tile gate is on`() {
        stubMobileAppRequest()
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
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts.map { it.isMobileApp }).containsOnly(true)
        assertThat(component.loggingData?.componentName).isEqualTo(SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME)
    }

    @Test
    fun `convert leaves the showroom carousel CTA untouched when the category renderable tile gate is on`() {
        stubMobileAppRequest()
        val products = productTokens.map { ProductForEnrichment(token = it) }
        val legacyComponent = recommender
            .convert(
                compilerContext(),
                data(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        renderableTileAdaptorResolverMock.enable()
        val renderableComponent = recommender
            .convert(
                compilerContext(),
                data(products),
                RecommenderProductTileTestFactory.recoveredProductBatch(products),
            )
            .single()

        assertThat(renderableComponent.carouselComponent!!.ctaButton).isNotNull()
        assertThat(renderableComponent.carouselComponent!!.ctaButton)
            .isEqualTo(legacyComponent.carouselComponent!!.ctaButton)
        assertThat(renderableComponent.carouselComponent!!.title).isEqualTo(legacyComponent.carouselComponent!!.title)
        assertThat(renderableComponent.onView).isEqualTo(legacyComponent.onView)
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

    private fun stubMobileAppRequest() {
        val requestInformation = mockk<RequestInformation>(relaxed = true) {
            every { isMobileApp } returns true
        }
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { stringTranslator.get("layout.server_driven_ui.shop_all") } returns "Shop all"
        val urlFactory = RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
        every { urlFactory.ctaLinkedPage(CTA_LINK) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").addPathSegment("showroom").build()
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns "faire://showroom"
    }

    private fun data(products: List<ProductForEnrichment>): CategoryPageShowroomMobileProductSduiDataV2 {
        return CategoryPageShowroomMobileProductSduiDataV2(
            recommenderClassName = "CategoryPageShowroomMobileProductLayoutSduiRecommenderV2",
            secondaryIdentifier = PATH_IDENTIFIER,
            onClickEventName = SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME,
            mainText = RAW_MAIN_TEXT,
            ctaText = RAW_CTA_TEXT,
            priority = SHOWROOM_MPP_PRODUCT_BANNER,
            ctaLink = CTA_LINK,
            recoveryKeys = products,
        )
    }

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true)
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setRequestId("test-request")
            setDisplayPage(CATEGORY_PAGE)
        }
    }
}
