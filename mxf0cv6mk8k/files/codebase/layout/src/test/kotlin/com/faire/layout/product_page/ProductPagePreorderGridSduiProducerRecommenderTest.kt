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
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_GRID
import com.faire.layout.OnClickEventNames.SHOP_ALL_BUTTON
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.GridStyle
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Type.LARGE_PRODUCT_GRID
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutRequest.GridSize
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SEASON_NAME = "Spring/Summer ’22"
private const val CTA_LINK = "/brand/b_123?filters=category%3Apreorder%3Aspring_2022%2Csorting%3Anewest"
private const val SHOP_ALL_COPY = "categories.shop_all"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPagePreorderGridSduiProducerRecommenderTest {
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

    init {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isWebMobile } returns false
        every { requestInformation.platformId } returns "android"
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        every { stringTranslator.get(any()) } answers { firstArg() }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        stubLineup(productCount = 15)
    }

    private val recommender = ProductPagePreorderGridSduiProducerRecommender(
        preorderSeasonLineupResolver = preorderSeasonLineupResolver,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = navigationResolver,
            ),
            requestInformationProvider = requestInformationProvider,
            containerStyleApplier = mockk<ProductTileContainerStyleApplier> {
                every { gridContainerStyle() } returns LeanProductTile.ContainerStyle.DEFAULT
            },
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
     * the retailer session resolving is not on its own enough to serve the grid.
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
    fun `produces returns null on a non-preorderable product`() {
        assertThat(recommender.produces(newContext(preorderable = false))).isNull()
    }

    @Test
    fun `produces returns null when preorderability is unknown`() {
        assertThat(recommender.produces(newContext(preorderable = null))).isNull()
    }

    @Test
    fun `produces returns null off the mobile app`() {
        every { requestInformation.isMobileApp } returns false

        assertThat(recommender.produces(newContext())).isNull()
    }

    @Test
    fun `produces returns null when the brand has no featured preorder season`() {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns null

        assertThat(recommender.produces(newContext())).isNull()
    }

    /** The viewed product is itself part of the season, so the grid must not list it again. */
    @Test
    fun `produces asks for the desktop grid window excluding the viewed product`() {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns null
        every {
            preorderSeasonLineupResolver.resolve(
                brandToken = brandToken,
                numProducts = 15,
                minProducts = 10,
                excludeProductToken = productToken,
            )
        } returns lineupOf(15)

        assertThat(recommender.produces(newContext())).isNotNull()
    }

    @Test
    fun `produces asks for the smaller mobile grid window when the request asks for a mobile grid`() {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns null
        every {
            preorderSeasonLineupResolver.resolve(
                brandToken = brandToken,
                numProducts = 8,
                minProducts = 4,
                excludeProductToken = productToken,
            )
        } returns lineupOf(8)

        assertThat(recommender.produces(newContext(gridSize = GridSize.MOBILE))).isNotNull()
    }

    @Test
    fun `produces keeps a full lineup intact`() {
        val data = recommender.produces(newContext()) as ProductPagePreorderGridSduiData

        assertThat(data.onClickEventName).isEqualTo("android$PDP_EVERGREEN_PREORDERS_GRID")
        assertThat(data.type).isEqualTo(ComponentType.LARGE_PRODUCT_GRID)
        assertThat(data.mainText).isEqualTo(SEASON_NAME)
        assertThat(data.ctaLink).isEqualTo(CTA_LINK)
        assertThat(data.recoveryKeys).hasSize(15)
    }

    /** 12 of a requested 15 would leave a ragged third row on a 5-wide grid, so fall back to two rows. */
    @Test
    fun `produces truncates a short lineup to whole rows`() {
        stubLineup(productCount = 12)

        val data = recommender.produces(newContext()) as ProductPagePreorderGridSduiData

        assertThat(data.recoveryKeys).hasSize(10)
    }

    @Test
    fun `produces keeps a short lineup that already fills whole rows`() {
        stubLineup(productCount = 10)

        val data = recommender.produces(newContext()) as ProductPagePreorderGridSduiData

        assertThat(data.recoveryKeys).hasSize(10)
    }

    @Test
    fun `convert returns empty when no tiles can be recovered`() {
        assertThat(recommender.convert(newContext(), gridData(), TileBatch.EMPTY)).isEmpty()
    }

    @Test
    fun `convert builds a large product grid of evaluate tiles with the season title and shop-all CTA`() {
        val products = products(10)

        val grid = recommender
            .convert(newContext(), gridData(products), stubBatch(products))
            .first()

        assertThat(grid.loggingData!!.componentName).isEqualTo("android$PDP_EVERGREEN_PREORDERS_GRID")
        assertThat(grid.loggingData!!.componentContainerDefinition).isNotNull()
        assertThat(grid.style!!.horizontalSpacing).isEqualTo(Spacing.R)
        assertThat(grid.style!!.bottomSpacing).isEqualTo(Spacing.S)

        with(grid.gridComponent!!) {
            assertThat(title!!.text).isEqualTo(SEASON_NAME)
            assertThat(tiles).hasSize(products.size)
            assertThat(tiles.mapToSet { it.productTile!!.variant }).isEqualTo(setOf(EVALUATE_TILE))
            assertThat(tiles.map { it.productTile!!.brandInfo }).allMatch { it == null }
            assertThat(columnLayout!!.fixed!!.responsiveNumColumns)
                .isEqualTo(ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5))
            assertThat(style).isEqualTo(GridStyle(rowSpacing = Spacing.R, columnSpacing = Spacing.XS))
            assertThat(truncationBehaviour!!.clip!!.maxRows).isEqualTo(5)
            assertThat(responsiveTruncationBehaviour!!.desktopAndAbove!!.clip!!.maxRows).isEqualTo(2)
            assertThat(gridHeaderCta!!.label).isEqualTo(SHOP_ALL_COPY)
            assertThat(ctaElement!!.variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
            assertThat(ctaElement!!.onClick.single { it.navigate != null }.navigate!!.link).isEqualTo(CTA_LINK)
            assertThat(ctaElement!!.onClick.single { it.logEvent != null }.logEvent!!.parameters)
                .containsExactly("android$PDP_EVERGREEN_PREORDERS_GRID", "req-1")
        }
    }

    @Test
    fun `convert appends the shop-all button component on SDUI requests`() {
        val products = products(10)

        val components = recommender.convert(newContext(), gridData(products), stubBatch(products))

        assertThat(components).hasSize(2)
        with(components.last()) {
            assertThat(loggingData!!.componentName)
                .isEqualTo("android$PDP_EVERGREEN_PREORDERS_GRID$SHOP_ALL_BUTTON")
            assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.R)
            val shopAllButton = buttonComponent!!.button!!.button!!
            assertThat(shopAllButton.variant).isEqualTo(ButtonUIElement.ButtonVariant.PRIMARY)
            assertThat(shopAllButton.label).isEqualTo(SHOP_ALL_COPY)
            assertThat(shopAllButton.contentDescription).isEqualTo(SHOP_ALL_COPY)
            assertThat(buttonComponent!!.button!!.onClick.single { it.navigate != null }.navigate!!.link)
                .isEqualTo(CTA_LINK)
        }
    }

    @Test
    fun `convert omits the shop-all button on non-SDUI requests`() {
        val products = products(10)
        val context = newContext(isSdui = false)

        assertThat(recommender.convert(context, gridData(products), stubBatch(products))).hasSize(1)
    }

    @Test
    fun `convert wraps an enriched LayoutElement on the legacy endpoint path`() {
        val products = products(10)
        val context = newContext(isSdui = false).setConvertToLegacyLayoutElementComponents(true)

        val layoutElement = recommender
            .convert(context, gridData(products), stubBatch(products))
            .single()
            .layoutElement!!

        assertThat(layoutElement.type).isEqualTo(LARGE_PRODUCT_GRID)
        assertThat(layoutElement.placement).isEqualTo(LayoutElement.Placement.INLINE)
        assertThat(layoutElement.onClickEventName).isEqualTo("android$PDP_EVERGREEN_PREORDERS_GRID")
        assertThat(layoutElement.mainText).isEqualTo(SEASON_NAME)
        assertThat(layoutElement.descriptionText).isNull()
        assertThat(layoutElement.ctaText).isEqualTo(SHOP_ALL_COPY)
        assertThat(layoutElement.buttonCtaText).isEqualTo(SHOP_ALL_COPY)
        assertThat(layoutElement.ctaLink).isEqualTo(CTA_LINK)
        assertThat(layoutElement.tokens).containsExactlyElementsOf(products.mapNotNull { it.token }.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductTile!!.product!!.token })
            .containsExactlyElementsOf(products.mapNotNull { it.token }.map { it.id })
    }

    private fun products(count: Int): List<ProductForEnrichment> =
        List(count) { ProductForEnrichment(token = Token.generate<PRODUCT>()) }

    private fun lineupOf(productCount: Int): PreorderSeasonLineupResolver.Lineup = PreorderSeasonLineupResolver.Lineup(
        seasonName = SEASON_NAME,
        ctaLink = CTA_LINK,
        productTokens = List(productCount) { Token.generate<PRODUCT>() },
    )

    private fun stubLineup(productCount: Int) {
        every { preorderSeasonLineupResolver.resolve(any(), any(), any(), any()) } returns lineupOf(productCount)
    }

    private fun gridData(products: List<ProductForEnrichment> = listOf()): ProductPagePreorderGridSduiData = ProductPagePreorderGridSduiData(
        platformId = "android",
        mainText = SEASON_NAME,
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
        preorderable: Boolean? = true,
        gridSize: GridSize? = null,
        isSdui: Boolean = true,
        sessionData: SessionData? = null,
    ): LayoutCompilerContext {
        val context = TestPreorderGridContext(
            sessionData = sessionData
                ?: retailerToken?.let { FakeRetailerSessionData(it) }
                ?: FakeLoggedOutSessionData,
            contextRequestInformation = requestInformation,
        )
        context.setProduct(product?.copy(preorderable = preorderable))
        context.setRequest(ProductPageLayoutRequest(isSDUI = isSdui, gridSize = gridSize))
        context.setRequestId("req-1")
        context.setPlatform(LayoutElement.Platform.APP)
        context.setDisplayPage(LayoutElement.DisplayPage.PRODUCT_PAGE)
        return context
    }

    private class TestPreorderGridContext(
        override val sessionData: SessionData,
        contextRequestInformation: RequestInformation,
    ) : UnimplementedLayoutCompilerContext() {
        override val requestInformation: RequestInformation = contextRequestInformation
    }
}
