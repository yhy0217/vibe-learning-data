package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderCarouselCtaButtonResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Slow Blink Pets"
private const val SEASON_NAME = "Spring/Summer ’22"
private const val CTA_LINK = "/brand/b_123?filters=category%3Apreorder%3Aspring_2022%2Csorting%3Anewest"
private const val RESOLVED_CTA_LINK = "https://www.faire.com$CTA_LINK"

/** The window the carousel asks for, distinct from the grid's. */
private const val CAROUSEL_NUM_PRODUCTS = 25
private const val CAROUSEL_MIN_PRODUCTS = 10

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageAtsPreorderSduiProducerRecommenderTest {
    private val preorderSeasonLineupResolver = mockk<PreorderSeasonLineupResolver>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val stringTranslator = mockk<StringTranslator>()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val retailerToken = Token.generate<RETAILER>()
    private val preorderProductTokens = List(12) { Token.generate<PRODUCT>() }
    private val lineup = PreorderSeasonLineupResolver.Lineup(
        seasonName = SEASON_NAME,
        ctaLink = CTA_LINK,
        productTokens = preorderProductTokens,
    )

    init {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isWebMobile } returns false
        every { requestInformation.platformId } returns "android"
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { stringTranslator.get(any()) } answers { firstArg() }
        every { stringTranslator.get(any(), *anyVararg()) } answers { firstArg() }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every { navigationResolver.resolveLink(any()) } returns RESOLVED_CTA_LINK
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns lineup
    }

    private val recommender = ProductPageAtsPreorderSduiProducerRecommender(
        preorderSeasonLineupResolver = preorderSeasonLineupResolver,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = navigationResolver,
            ),
        ),
        carouselCtaButtonResolver = RecommenderCarouselCtaButtonResolver(
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            navigationResolver = navigationResolver,
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
        stringTranslator = stringTranslator,
    )

    @Test
    fun `produces returns null when the retailer is logged out`() {
        assertThat(recommender.produces(newContext(retailerToken = null))).isNull()
    }

    /**
     * A retailer-scoped session can still carry no user token, and this surface is logged-in only, so
     * the retailer session resolving is not on its own enough to serve the carousel.
     */
    @Test
    fun `produces returns null for a retailer session with no logged-in user`() {
        val context = newContext(sessionData = FakeRetailerSessionData(retailerToken, userToken = null))

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the product is missing from the context`() {
        assertThat(recommender.produces(newContext(product = null))).isNull()
    }

    @Test
    fun `produces returns null when the brand name is missing from the context`() {
        assertThat(recommender.produces(newContext(brandName = null))).isNull()
    }

    @Test
    fun `produces returns null off the mobile app`() {
        every { requestInformation.isMobileApp } returns false

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `produces returns null on a preorderable product`() {
        assertThat(recommender.produces(newContext(preorderable = true))).isNull()
    }

    @Test
    fun `produces returns null when preorderability is unknown`() {
        assertThat(recommender.produces(newContext(preorderable = null))).isNull()
    }

    @Test
    fun `produces returns null when the brand has no featured preorder season`() {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns null

        assertThat(recommender.produces(newContext())).isNull()
    }

    /**
     * The carousel promotes the whole season, so unlike the grid it asks for a 25-product window and
     * does not exclude the product being viewed (it is not part of the preorder season).
     */
    @Test
    fun `produces asks for the carousel product window without excluding the viewed product`() {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns null
        every {
            preorderSeasonLineupResolver.resolve(
                brandToken = brandToken,
                numProducts = CAROUSEL_NUM_PRODUCTS,
                minProducts = CAROUSEL_MIN_PRODUCTS,
                excludeProductToken = null,
            )
        } returns lineup

        assertThat(recommender.produces(newContext())).isNotNull()
    }

    @Test
    fun `produces returns the season copy, CTA link, and lineup in rank order`() {
        every { stringTranslator.get("layout.api.product.preorder_carousel.description", BRAND_NAME) } returns
            "The newest season from $BRAND_NAME is now available to preorder."
        every { stringTranslator.get("layout.api.product.preorder_carousel.button_text", SEASON_NAME) } returns
            "Shop All $SEASON_NAME"

        val data = recommender.produces(newContext()) as ProductPageAtsPreorderSduiData

        assertThat(data.onClickEventName).isEqualTo("android$PDP_EVERGREEN_PREORDERS_CAROUSEL")
        assertThat(data.type).isEqualTo(ComponentType.HIGHLIGHTED_PRODUCTS_CAROUSEL)
        assertThat(data.mainText).isEqualTo(SEASON_NAME)
        assertThat(data.descriptionText)
            .isEqualTo("The newest season from $BRAND_NAME is now available to preorder.")
        assertThat(data.buttonCtaText).isEqualTo("Shop All $SEASON_NAME")
        assertThat(data.ctaLink).isEqualTo(CTA_LINK)
        assertThat(data.recoveryKeys.map { it.token })
            .containsExactlyElementsOf(preorderProductTokens)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered`() {
        assertThat(recommender.convert(newContext(), carouselData(), TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert builds a mobile-app carousel of evaluate tiles with the season title and subtitle`() {
        val products = preorderProductTokens.map { ProductForEnrichment(token = it) }

        val component = recommender
            .convert(newContext(), carouselData(products), stubBatch(products))
            .single()

        assertThat(component.loggingData!!.componentName)
            .isEqualTo("android$PDP_EVERGREEN_PREORDERS_CAROUSEL")
        assertThat(component.loggingData!!.componentContainerDefinition).isNotNull()
        assertThat(component.style!!.responsiveHorizontalSpacing!!.mobileAndAbove)
            .isEqualTo(Spacing.SPACING_NONE)

        with(component.carouselComponent!!) {
            assertThat(title!!.text).isEqualTo(SEASON_NAME)
            assertThat(subTitle!!.text).isEqualTo("preorder description")
            assertThat(style!!.tileWidth)
                .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
            assertThat(style!!.tileSpacing).isNull()
            assertThat(style!!.responsiveTileSpacing).isNull()
            assertThat(style!!.navigationControl)
                .isEqualTo(CarouselStyle.NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
            assertThat(tiles).hasSize(products.size)
            assertThat(tiles.mapToSet { it.productTile!!.variant }).isEqualTo(setOf(EVALUATE_TILE))
            assertThat(tiles.map { it.productTile!!.brandInfo }).allMatch { it == null }
            assertThat(tiles.mapNotNull { it.buttonTile }).isEmpty()
            assertThat(ctaButton!!.onClick.single().navigate!!.link).isEqualTo(RESOLVED_CTA_LINK)
        }
    }

    @Test
    fun `convert wraps an enriched LayoutElement on the legacy endpoint path`() {
        val products = preorderProductTokens.map { ProductForEnrichment(token = it) }
        val context = newContext().setConvertToLegacyLayoutElementComponents(true)

        val layoutElement = recommender
            .convert(context, carouselData(products), stubBatch(products))
            .single()
            .layoutElement!!

        assertThat(layoutElement.type).isEqualTo(HIGHLIGHTED_PRODUCTS_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(LayoutElement.Placement.INLINE)
        assertThat(layoutElement.onClickEventName).isEqualTo("android$PDP_EVERGREEN_PREORDERS_CAROUSEL")
        assertThat(layoutElement.mainText).isEqualTo(SEASON_NAME)
        assertThat(layoutElement.descriptionText).isEqualTo("preorder description")
        assertThat(layoutElement.ctaText).isEqualTo("layout.api.product.preorder.cta")
        assertThat(layoutElement.buttonCtaText).isEqualTo("preorder button")
        assertThat(layoutElement.ctaLink).isEqualTo(CTA_LINK)
        assertThat(layoutElement.isHighlightedBrandForPromotionalEvent).isFalse()
        assertThat(layoutElement.tokens).containsExactlyElementsOf(preorderProductTokens.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductTile!!.product!!.token })
            .containsExactlyElementsOf(preorderProductTokens.map { it.id })
    }

    private fun carouselData(products: List<ProductForEnrichment> = listOf()): ProductPageAtsPreorderSduiData = ProductPageAtsPreorderSduiData(
        platformId = "android",
        mainText = SEASON_NAME,
        descriptionText = "preorder description",
        buttonCtaText = "preorder button",
        ctaLink = CTA_LINK,
        recoveryKeys = products,
    )

    private fun stubBatch(products: List<ProductForEnrichment>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith {
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = it.token.id)),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun newContext(
        retailerToken: Token<RETAILER>? = this.retailerToken,
        product: LayoutProduct? = LayoutProduct(token = productToken.id, brandToken = brandToken.id),
        preorderable: Boolean? = false,
        brandName: String? = BRAND_NAME,
        sessionData: SessionData? = null,
    ): LayoutCompilerContext {
        val context = TestPreorderCarouselContext(
            sessionData = sessionData
                ?: retailerToken?.let { FakeRetailerSessionData(it) }
                ?: FakeLoggedOutSessionData,
            contextRequestInformation = requestInformation,
        )
        context.setProduct(product?.copy(preorderable = preorderable))
        context.setBrand(brandName?.let { LayoutBrand(token = brandToken.id, name = it) })
        context.setRequest(ProductPageLayoutRequest(isSDUI = true))
        context.setRequestId("req-1")
        context.setPlatform(LayoutElement.Platform.APP)
        context.setDisplayPage(LayoutElement.DisplayPage.PRODUCT_PAGE)
        return context
    }

    private class TestPreorderCarouselContext(
        override val sessionData: SessionData,
        contextRequestInformation: RequestInformation,
    ) : UnimplementedLayoutCompilerContext() {
        override val requestInformation: RequestInformation = contextRequestInformation
    }
}
