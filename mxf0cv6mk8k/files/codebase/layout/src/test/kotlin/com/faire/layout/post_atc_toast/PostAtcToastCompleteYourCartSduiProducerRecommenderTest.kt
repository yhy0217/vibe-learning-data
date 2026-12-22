package com.faire.layout.post_atc_toast

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.POST_ATC_TOAST_SHOW_MSRP_261007
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.cart.CartRecommendationResolver
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.recommendations.FaireSourceAtcMiniShopRecommendationService
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.MoneyFormatter
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileActions
import com.faire.proto.tiles.presentation.RenderableProductTileBadgesSection
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileInfoLine
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.proto.tiles.presentation.RenderableProductTileProductInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "test-request-id"
private const val BRAND_NAME = "Test Brand"
private const val CANDIDATE_COUNT = 50
private const val FORMATTED_MINIMUM = "$100"

private val PRICE = RenderableProductTileProductInfoSection.Price(
    display = RenderableProductTileProductInfoSection.DisplayPrice(
        formattedWholesalePrice = "$10",
        formattedRetailPrice = "$20",
    ),
)

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class PostAtcToastCompleteYourCartSduiProducerRecommenderTest {
    private val cartRecommendationResolver = mockk<CartRecommendationResolver>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>(relaxed = true)
    private val faireSourceRecommendationService = mockk<FaireSourceAtcMiniShopRecommendationService>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()

    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandToken: Token<BRAND> = Token.generate()
    private val cartToken: Token<CART> = Token.generate()
    private val productTokens = List(3) { Token.generate<PRODUCT>() }
    private val products = productTokens.map { ProductForEnrichment(token = it) }
    private val justAddedProductTokens = List(2) { Token.generate<PRODUCT>() }

    private val adaptorContexts = mutableListOf<RenderableProductTileAdaptorContext>()
    private val renderableProductTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor> {
        every { adapt(any(), capture(adaptorContexts)) } answers {
            fullRenderableTile(productToken = firstArg<ProductTileData>().product?.token)
        }
    }

    private val tileResolver = testRecommenderProductTileResolver(
        requestInformationProvider = requestInformationProvider,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationResolver = sduiNavigationLinkResolver,
    )

    private val recommender = PostAtcToastCompleteYourCartSduiProducerRecommender(
        settings = settings,
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        titleResolver = PostAtcToastTitleResolver(
            stringTranslator = NoopStringTranslator(),
            moneyFormatter = moneyFormatter,
            faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        ),
        layoutEntitiesProvider = layoutEntitiesProvider,
        cartRecommendationResolver = cartRecommendationResolver,
        faireSourceRecommendationService = faireSourceRecommendationService,
        productGridBuilder = testRecommenderProductGridBuilder(
            tileResolver = tileResolver,
            requestInformationProvider = requestInformationProvider,
        ),
        tileResolver = tileResolver,
        renderableProductTileAdaptor = renderableProductTileAdaptor,
    )

    @BeforeEach
    fun setUp() {
        every { requestInformationProvider.getIfInScope() } returns null

        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()

        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), any())
        } returns false

        every { settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT) } returns CANDIDATE_COUNT
        every { settings.get(retailerToken, POST_ATC_TOAST_SHOW_MSRP_261007) } returns true

        val faireSourceMinimum = moneyOf(amount = 10_000L, currency = CurrencyUnit.USD)
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount() } returns faireSourceMinimum
        every { moneyFormatter.format(money = faireSourceMinimum, showCents = any()) } returns FORMATTED_MINIMUM
    }

    @Test
    fun `produces keeps a partial row on both the same-brand and Faire Source paths`() {
        val partial = products.take(1)
        stubResolver(CartRecommendations.Resolved(recommendedProducts = partial.map { it.toProto() }))
        val sameBrandData = recommender.produces(compilerContext()) as PostAtcToastCompleteYourCartSduiData
        assertThat(sameBrandData.recoveryKeys).containsExactlyElementsOf(partial)

        stubFaireSourceToast()
        stubFaireSourceRecommendations(partial)
        val faireSourceData = recommender.produces(
            compilerContext(addedProductTokens = justAddedProductTokens),
        ) as PostAtcToastCompleteYourCartSduiData
        assertThat(faireSourceData.recoveryKeys).containsExactlyElementsOf(partial)
    }

    @Test
    fun `produces returns null when required request context is missing`() {
        assertThat(recommender.produces(compilerContext(withRetailerToken = false))).isNull()
        assertThat(recommender.produces(compilerContext(identifier = "not-a-brand-token"))).isNull()
        assertThat(recommender.produces(compilerContext(activeCartToken = null))).isNull()
    }

    @Test
    fun `produces returns null when neither path has anything to show`() {
        listOf(
            CartRecommendations.EmptyCart,
            CartRecommendations.RetrievalError,
            CartRecommendations.NoRecommendations(),
            CartRecommendations.Resolved(recommendedProducts = listOf()),
        ).forEach { outcome ->
            stubResolver(outcome)

            assertThat(recommender.produces(compilerContext())).isNull()
        }

        stubFaireSourceToast()
        stubFaireSourceRecommendations(listOf())
        assertThat(recommender.produces(compilerContext(addedProductTokens = justAddedProductTokens))).isNull()
    }

    @Test
    fun `produces forwards the added products and carries the resolved recommendations in order`() {
        val justAdded = List(2) { Token.generate<PRODUCT>() }
        stubResolver(CartRecommendations.Resolved(recommendedProducts = products.map { it.toProto() }), addedProductTokens = justAdded)

        val data = recommender.produces(compilerContext(addedProductTokens = justAdded)) as PostAtcToastCompleteYourCartSduiData

        assertThat(data.onClickEventName).isEqualTo(POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID)
        assertThat(data.recoveryKeys).containsExactlyElementsOf(products)
    }

    @Test
    fun `produces resolves cross-brand Faire Source recommendations sectioned by the client's minimum flag`() {
        stubFaireSourceToast()
        stubFaireSourceRecommendations(products)
        // cartRecommendationResolver is a strict mock with no stub, so same-brand retrieval would fail here.

        mapOf(
            null to PostAtcToastRecommendationSection.FAIRE_SOURCE,
            false to PostAtcToastRecommendationSection.FAIRE_SOURCE_UNDER_MINIMUM,
            true to PostAtcToastRecommendationSection.FAIRE_SOURCE,
        ).forEach { (isMinimumReached, section) ->
            val context = compilerContext(
                addedProductTokens = justAddedProductTokens,
                isFaireSourceMinimumReached = isMinimumReached,
            )
            val data = recommender.produces(context) as PostAtcToastCompleteYourCartSduiData
            with(data) {
                assertThat(recoveryKeys).containsExactlyElementsOf(products)
                assertThat(this.section).isEqualTo(section)
            }
        }
    }

    @Test
    fun `produces does not resolve a Faire Source brand when nothing was added`() {
        stubFaireSourceToast()
        // Both resolvers are strict mocks with no stub, so any retrieval would fail here.
        assertThat(recommender.produces(compilerContext())).isNull()
    }

    @Test
    fun `convert builds a three-across grid of condensed tiles trimmed to image, price and quick add`() {
        val grid = convert(products, batchRecovering(products, withBrand = true)).single().gridComponent!!

        assertThat(grid.renderedTokens()).containsExactlyElementsOf(productTokens.map { it.id })
        with(grid.columnLayout!!.fixed!!.responsiveNumColumns!!) {
            assertThat(listOf(mobileAndAbove, tabletAndAbove, desktopAndAbove, xLargeAndAbove)).containsOnly(3)
        }
        assertThat(grid.style!!.columnSpacing).isEqualTo(Spacing.S)
        assertThat(adaptorContexts).isNotEmpty().allSatisfy {
            assertThat(it.variant).isEqualTo(ProductTileVariant.CONDENSED)
            assertThat(it.showFavouriteOnlyWhenFavourited).isTrue()
        }
        assertThat(grid.renderableTiles()).allSatisfy {
            assertThat(it.media)
                .isEqualTo(RenderableProductTileMediaSection(content = RenderableProductTileMediaSection.Content()))
            assertThat(it.productInfo).isEqualTo(RenderableProductTileProductInfoSection(price = PRICE))
            assertThat(it.badges).isNull()
            assertThat(it.tags).isNull()
            assertThat(it.brandInfo).isNull()
            assertThat(it.actions!!.mediaOverlayBottomEnd!!.quickAdd).isNotNull()
        }
    }

    @Test
    fun `convert drops the MSRP while the MSRP setting is off`() {
        every { settings.get(retailerToken, POST_ATC_TOAST_SHOW_MSRP_261007) } returns false

        val grid = convert(products, batchRecovering(products)).single().gridComponent!!

        assertThat(grid.renderableTiles().map { it.productInfo!!.price!!.display!!.formattedRetailPrice })
            .hasSameSizeAs(products)
            .containsOnlyNulls()
    }

    @Test
    fun `convert attaches the resolver's on-view settings to the grid container`() {
        val component = convert(
            candidates = products,
            batch = batchRecovering(products),
            settingsToAssignOnView = listOf("SOME_SEARCH_ASSIGNED_SETTING"),
        ).single()

        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly("SOME_SEARCH_ASSIGNED_SETTING")
    }

    @Test
    fun `convert titles the grid by section and shows brand names only on Faire Source tiles`() {
        val batch = batchRecovering(products, withBrand = true)

        with(convert(products, batch).single().gridComponent!!) {
            assertThat(title!!.text).isEqualTo("layout.post_atc_toast.complete_your_cart.title")
            assertThat(condensedBrandNames()).hasSameSizeAs(products).containsOnlyNulls()
        }
        with(gridFor(PostAtcToastRecommendationSection.FAIRE_SOURCE, batch)) {
            assertThat(title!!.text).isEqualTo("layout.post_atc_toast.complete_your_cart.faire_source.title")
            assertThat(condensedBrandNames()).hasSameSizeAs(products).containsOnly(BRAND_NAME)
        }
        assertThat(gridFor(PostAtcToastRecommendationSection.FAIRE_SOURCE_UNDER_MINIMUM, batch).title!!.text)
            .isEqualTo(
                "layout.post_atc_toast.complete_your_cart.faire_source.under_minimum.title:" +
                    "orderMinimum=$FORMATTED_MINIMUM",
            )
    }

    @Test
    fun `convert styles every section title as medium paragraph text`() {
        val batch = batchRecovering(products, withBrand = true)

        PostAtcToastRecommendationSection.entries.forEach { section ->
            with(gridFor(section, batch)) {
                assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
                assertThat(title!!.style!!.decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
                assertThat(gridTitle!!.slateTextSegments.single().decorators).containsExactly(TextDecorator.EMPHASIS)
            }
        }
    }

    @Test
    fun `convert backfills past unrecovered keys and caps the grid at three tiles`() {
        val candidates = List(5) { ProductForEnrichment(token = Token.generate<PRODUCT>()) }
        val recoverable = candidates.drop(1)

        val grid = convert(candidates, batchRecovering(recoverable)).single().gridComponent!!

        assertThat(grid.renderedTokens()).containsExactlyElementsOf(recoverable.take(3).map { it.token }.map { it.id })
    }

    @Test
    fun `convert keeps a partial row in three columns and drops the grid only when nothing recovers`() {
        val recoverable = products.take(2)

        val grid = convert(products, batchRecovering(recoverable)).single().gridComponent!!

        assertThat(grid.renderedTokens()).containsExactlyElementsOf(recoverable.map { it.token }.map { it.id })
        assertThat(grid.columnLayout!!.fixed!!.responsiveNumColumns!!.mobileAndAbove).isEqualTo(3)
        assertThat(convert(products, batchRecovering(listOf()))).isEmpty()
    }

    private fun batchRecovering(recoverable: List<ProductForEnrichment>, withBrand: Boolean = false): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(any()) } returns recoverable.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = rpc.token.id, brandToken = brandToken.id),
                ),
                brand = if (withBrand) LeanProductTile.Brand(token = brandToken.id, name = BRAND_NAME) else null,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun convert(
        candidates: List<ProductForEnrichment>,
        batch: TileBatch,
        settingsToAssignOnView: List<String> = listOf(),
        section: PostAtcToastRecommendationSection = PostAtcToastRecommendationSection.SAME_BRAND,
    ): List<Component> =
        recommender.convert(
            compilerContext(),
            PostAtcToastCompleteYourCartSduiData(
                onClickEventName = POST_ATC_TOAST_COMPLETE_YOUR_CART_PRODUCT_GRID,
                recoveryKeys = candidates,
                settingsToAssignOnView = settingsToAssignOnView,
                section = section,
            ),
            batch,
        )

    private fun GridComponent.renderableTiles(): List<RenderableProductTile> =
        tiles.mapNotNull { it.renderableProductTile }

    private fun GridComponent.renderedTokens(): List<String> = renderableTiles().mapNotNull { it.metadata?.productToken }

    private fun GridComponent.condensedBrandNames(): List<String?> =
        renderableTiles().map { it.brandInfo?.variant?.mobileAndAbove?.condensed?.name?.brandName }

    private fun fullRenderableTile(productToken: String?): RenderableProductTile = RenderableProductTile(
        media = RenderableProductTileMediaSection(
            content = RenderableProductTileMediaSection.Content(),
            optionsDetails = RenderableProductTileMediaSection.OptionsDetails(
                swatchDetails = RenderableProductTileMediaSection.OptionsDetails.SwatchDetails(totalSwatchCount = 4),
            ),
        ),
        badges = RenderableProductTileBadgesSection(),
        tags = RenderableProductTileTagsSection(),
        productInfo = RenderableProductTileProductInfoSection(
            name = RenderableProductTileProductInfoSection.Name(value_ = "Product name"),
            price = PRICE,
            infoLines = listOf(RenderableProductTileInfoLine(text = "Ships in 3 days")),
        ),
        brandInfo = RenderableProductTileBrandInfoSection(brandToken = brandToken.id),
        actions = RenderableProductTileActions(
            mediaOverlayBottomEnd = RenderableProductTileActions.BottomEndOverlay(
                quickAdd = RenderableProductTileActions.QuickAddMetadata(),
            ),
        ),
        metadata = RenderableProductTileMetadata(productToken = productToken),
    )

    private fun gridFor(section: PostAtcToastRecommendationSection, batch: TileBatch): GridComponent =
        convert(products, batch, section = section).single().gridComponent!!

    private fun stubFaireSourceToast() {
        every {
            faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusAndRetailer(any(), any())
        } returns true
    }

    private fun stubFaireSourceRecommendations(result: List<ProductForEnrichment>) {
        every {
            faireSourceRecommendationService.fetchAnchoredRecommendations(
                retailerToken = retailerToken,
                surface = FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST,
                anchorProductTokens = justAddedProductTokens.map { it.id },
                requestId = REQUEST_ID,
                maxNumResults = CANDIDATE_COUNT,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.POST_ADD_TO_CART_TOAST_COMPLETE_YOUR_CART_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns result.map { it.toProto() }
    }

    private fun stubResolver(
        result: CartRecommendations,
        addedProductTokens: List<Token<PRODUCT>> = listOf(),
    ) {
        every {
            cartRecommendationResolver.resolve(
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
                requestId = REQUEST_ID,
                maxNumResults = CANDIDATE_COUNT,
                justAddedProductTokens = addedProductTokens,
            )
        } returns result
    }

    private fun compilerContext(
        identifier: String? = PostAtcToastLayoutCompiler.buildIdentifier(retailerToken, brandToken),
        withRetailerToken: Boolean = true,
        activeCartToken: String? = cartToken.id,
        addedProductTokens: List<Token<PRODUCT>> = listOf(),
        isFaireSourceMinimumReached: Boolean? = null,
    ): UnimplementedLayoutCompilerContext {
        val testRetailerToken = retailerToken
        val sessionDataMock = mockk<SessionData>()
        every { sessionDataMock.retailerToken } returns if (withRetailerToken) testRetailerToken else null
        every { sessionDataMock.isEmployeeImpersonating } returns false
        val ctx = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = sessionDataMock
            override val retailerTokenOptional: Token<RETAILER>? =
                if (withRetailerToken) testRetailerToken else null
            override val retailer: LayoutRetailer? = LayoutRetailer(
                token = testRetailerToken.id,
                activeCartToken = activeCartToken,
                countryCode = "USA",
            )
        }
        ctx.setRequestId(REQUEST_ID)
        ctx.setRequest(
            GetPostAtcToastRequest(
                productTokens = addedProductTokens.map { it.id },
                isFaireSourceMinimumReached = isFaireSourceMinimumReached,
            ),
        )
        if (identifier != null) {
            ctx.setIdentifier(identifier)
        }
        return ctx
    }
}
