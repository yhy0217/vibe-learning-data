package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.CartRecommendationSetting.CART_PAGE_REORDER_CAROUSEL_ENABLED_260407
import com.faire.layout.CartRecommendationSetting.CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS
import com.faire.layout.CartRecommendationSetting.FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS
import com.faire.layout.OnClickEventNames.CHECKOUT_BRAND_REORDER_PRODUCTS
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.cart.CartRecommendationResolver.CartRecommendations
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Labels.OUTCOME
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.BELOW_MIN_TILES
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.EMPTY_CART_READ
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.EMPTY_RPC_RESPONSE
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.REORDER_FILTER_BELOW_MIN
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.RETRIEVAL_ERROR
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.SHOWN
import com.faire.layout.cart.metrics.CompleteYourCartOutcomeMetric.Outcome.TILE_RESOLUTION_FAILED
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.localization.NoopStringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val REQUEST_ID = "test-request-id"

@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@ExtendWith(TestMetricsExtension::class)
internal class CartDetailsPageCompleteYourCartSduiProducerRecommenderTest {
    private val cartRecommendationResolver = mockk<CartRecommendationResolver>()
    private val shouldShowVerticalImageChecker = mockk<ShouldShowVerticalImageChecker>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private val retailerToken: Token<RETAILER> = Token.generate()
    private val brandToken: Token<BRAND> = Token.generate()
    private val cartToken: Token<CART> = Token.generate()

    private val recommender = CartDetailsPageCompleteYourCartSduiProducerRecommender(
        settings = settings,
        stringTranslator = NoopStringTranslator(),
        cartRecommendationResolver = cartRecommendationResolver,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        shouldShowVerticalImageChecker = shouldShowVerticalImageChecker,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    @BeforeEach
    fun setUp() {
        every { requestInformationProvider.getIfInScope() } returns null
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null

        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<Token<BRAND>>()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").addPathSegment("brand").addPathSegment(brandToken.id).build()

        every { settings.get(CART_RECOMMENDATIONS_RPC_CANDIDATE_COUNT) } returns 50
        every { settings.get(FULL_CART_RECOMMENDATIONS_MIN_PRODUCTS) } returns 4
        every { settings.get(FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS) } returns 20
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns false
    }

    // ---- produces() ----

    @Test
    fun `produces - returns null when the request is missing a retailer, brand, or active cart`() {
        stubResolvedRecommendations()

        assertThat(recommender.produces(compilerContext(withRetailerToken = false))).isNull()
        assertThat(recommender.produces(compilerContext(identifier = retailerToken.id))).isNull()
        assertThat(recommender.produces(compilerContext(activeCartToken = null))).isNull()
        assertNoOutcomeRecorded()
    }

    @Test
    fun `produces - returns null and records EMPTY_CART_READ when the brand cart is empty`() {
        stubResolver(CartRecommendations.EmptyCart)

        assertThat(recommender.produces(compilerContext())).isNull()
        assertOnlyOutcomeRecorded(EMPTY_CART_READ)
    }

    @Test
    fun `produces - returns null and records EMPTY_RPC_RESPONSE when the RPC returns no products`() {
        stubResolver(CartRecommendations.NoRecommendations())

        assertThat(recommender.produces(compilerContext())).isNull()
        assertOnlyOutcomeRecorded(EMPTY_RPC_RESPONSE)
    }

    @Test
    fun `produces - returns null and records RETRIEVAL_ERROR when retrieval failed`() {
        stubResolver(CartRecommendations.RetrievalError)

        assertThat(recommender.produces(compilerContext())).isNull()
        assertOnlyOutcomeRecorded(RETRIEVAL_ERROR)
    }

    @Test
    fun `produces - returns data populated from the resolver`() {
        val products = stubResolvedRecommendations()

        val result = (recommender.produces(compilerContext()) as CartDetailsPageCompleteYourCartSduiData)

        assertThat(result.onClickEventName).isEqualTo(CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS)
        assertThat(result.recoveryKeys).containsExactlyElementsOf(products)
        assertThat(result.settingsToAssignOnView).containsExactly("some_search_setting")
        assertThat(result.showVerticalImagery).isTrue()
        assertThat(result.brandPagePath).isEqualTo("/brand/${brandToken.id}")
        assertNoOutcomeRecorded()
    }

    // ---- finalAdjustment() ----

    @Test
    fun `finalAdjustment - passes through unchanged when reorder XP is off`() {
        val data = fakeData()
        val reorderData = fakeReorderSduiData(listOf(data.recoveryKeys.first()))

        val result = recommender.finalAdjustment(compilerContext(), data, listOf(reorderData))

        assertThat(result).isEqualTo(data)
    }

    @Test
    fun `finalAdjustment - passes through unchanged when no reorder data is present`() {
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        val data = fakeData()

        val result = recommender.finalAdjustment(compilerContext(), data, listOf())

        assertThat(result).isEqualTo(data)
    }

    @Test
    fun `finalAdjustment - drops products the SDUI reorder recommender is rendering, reading effective keys`() {
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        val data = fakeData(count = 5)
        val overlapping = data.recoveryKeys.first()
        // Raw recoveryKeys don't overlap; effective keys (set below) do — proves the exclusion reads
        // effective keys, not raw.
        val reorderData = fakeReorderSduiData(recoveryKeys = listOf(ProductForEnrichment(token = Token.generate<PRODUCT>())))
        val context = compilerContext()
        context.setModifiedRecoveryKeys(reorderData, listOf(overlapping))

        val result = recommender.finalAdjustment(context, data, listOf(reorderData))!!

        assertThat(result.recoveryKeys).doesNotContain(overlapping)
        assertThat(result.recoveryKeys).hasSize(data.recoveryKeys.size - 1)
    }

    @Test
    fun `finalAdjustment - drops products the legacy LayoutElement reorder recommender is rendering`() {
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        val data = fakeData(count = 5)
        val overlapping = data.recoveryKeys.first()
        val legacyReorderData = LayoutElement(
            type = LayoutElement.Type.HIGHLIGHTED_PRODUCTS_CAROUSEL,
            onClickEventName = CHECKOUT_BRAND_REORDER_PRODUCTS,
            recommenderClassName = "CartDetailsPageReorderRecommender",
            tokens = listOf(overlapping.token!!).map { it.id },
        ).toLayoutElementRecommenderData()

        val result = recommender.finalAdjustment(compilerContext(), data, listOf(legacyReorderData))!!

        assertThat(result.recoveryKeys).doesNotContain(overlapping)
        assertThat(result.recoveryKeys).hasSize(data.recoveryKeys.size - 1)
    }

    @Test
    fun `finalAdjustment - does not resurrect its own products that content filtering dropped`() {
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        val data = fakeData(count = 8)
        // Simulates content filtering having already dropped 2 keys; reading data.recoveryKeys would
        // resurrect them.
        val effectiveKeys = data.recoveryKeys.take(6)
        val context = compilerContext()
        context.setModifiedRecoveryKeys(data, effectiveKeys)
        val reorderData = fakeReorderSduiData(listOf(effectiveKeys.first()))

        val result = recommender.finalAdjustment(context, data, listOf(reorderData))!!

        assertThat(result.recoveryKeys).containsExactlyElementsOf(effectiveKeys.drop(1))
        assertThat(result.recoveryKeys).doesNotContainAnyElementsOf(data.recoveryKeys.drop(6))
    }

    @Test
    fun `finalAdjustment - evaluates the minimum against the effective keys remaining after exclusion`() {
        every {
            settings.get(any<RetailerSessionData>(), CART_PAGE_REORDER_CAROUSEL_ENABLED_260407)
        } returns true
        val data = fakeData(count = 8)
        val effectiveKeys = data.recoveryKeys.take(4)
        val context = compilerContext()
        context.setModifiedRecoveryKeys(data, effectiveKeys)
        val reorderData = fakeReorderSduiData(listOf(effectiveKeys.first()))

        val result = recommender.finalAdjustment(context, data, listOf(reorderData))

        assertThat(result).isNull()
        assertOnlyOutcomeRecorded(REORDER_FILTER_BELOW_MIN)
    }

    // ---- convert() ----

    @Test
    fun `convert - returns empty and records BELOW_MIN_TILES when fewer than the minimum resolve`() {
        val data = fakeData(count = 4)
        val batch = fakeBatch(data.recoveryKeys.take(3))

        val result = recommender.convert(compilerContext(), data, batch)

        assertThat(result).isEmpty()
        assertOnlyOutcomeRecorded(BELOW_MIN_TILES)
    }

    @Test
    fun `convert - returns empty and records TILE_RESOLUTION_FAILED when no tile resolves`() {
        val data = fakeData(count = 4)
        val batch = fakeBatch(listOf())

        val result = recommender.convert(compilerContext(), data, batch)

        assertThat(result).isEmpty()
        assertOnlyOutcomeRecorded(TILE_RESOLUTION_FAILED)
    }

    @Test
    fun `convert - records SHOWN and renders the carousel when enough tiles resolve`() {
        val data = fakeData(count = 4)

        val result = recommender.convert(compilerContext(), data, fakeBatch(data.recoveryKeys))

        assertThat(result).hasSize(1)
        assertOnlyOutcomeRecorded(SHOWN)
    }

    @Test
    fun `convert - reads the productCandidateId-stamped effective keys, not the data's own recoveryKeys`() {
        val data = fakeData(count = 4)
        val context = compilerContext()
        // Effective keys carry different productCandidateIds than data.recoveryKeys; reading the latter
        // would resolve nothing.
        val effectiveKeys = data.recoveryKeys.mapIndexed { i, rpc -> rpc.copy(impressionId = "effective-$i") }
        context.setModifiedRecoveryKeys(data, effectiveKeys)
        val batch = fakeBatch(effectiveKeys)

        val component = recommender.convert(context, data, batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.carouselComponent!!.tiles).hasSize(4)
    }

    @Test
    fun `convert - renders the carousel with title, componentName, and onView assignments`() {
        val data = fakeData(count = 4).copy(settingsToAssignOnView = listOf("search_setting_a"))
        val batch = fakeBatch(data.recoveryKeys)

        val component = recommender.convert(compilerContext(), data, batch).single()

        assertThat(component.carouselComponent).isNotNull()
        assertThat(component.loggingData?.componentName).isEqualTo(CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS)
        assertThat(component.carouselComponent!!.tiles).hasSize(data.recoveryKeys.size)
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly("search_setting_a")
    }

    @Test
    fun `convert - caps the tiles that resolved, so unresolved leading keys don't consume the budget`() {
        every { settings.get(FULL_CART_RECOMMENDATIONS_MAX_PRODUCTS) } returns 2
        val data = fakeData(count = 6)
        // First two candidates won't resolve — proves the cap applies to resolved tiles, not candidates.
        val resolving = data.recoveryKeys.drop(2)
        val batch = fakeBatch(resolving)

        val component = recommender.convert(compilerContext(), data, batch).single()

        assertThat(component.carouselComponent!!.tiles).hasSize(2)
        assertOnlyOutcomeRecorded(SHOWN)
    }

    @Test
    fun `convert - adapts tiles to renderable product tiles when the rest of SDUI gate is on`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)
        val data = fakeData(count = 4)

        val component = recommender.convert(compilerContext(), data, fakeBatch(data.recoveryKeys)).single()

        assertThat(component.carouselComponent!!.tiles).hasSize(4).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.productTile).isNull()
        }
    }

    @Test
    fun `convert - keeps legacy product tiles when the rest of SDUI gate is off`() {
        val data = fakeData(count = 4)

        val component = recommender.convert(compilerContext(), data, fakeBatch(data.recoveryKeys)).single()

        assertThat(component.carouselComponent!!.tiles).hasSize(4).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile ?: tile.productTile).isNotNull()
        }
    }

    // ---- config ----

    @Test
    fun `minTileOverride is 0, so the framework never drops the data before convert can record an outcome`() {
        assertThat(recommender.getMinTileOverride()).isEqualTo(0)
    }

    // ---- helpers ----

    private fun assertOnlyOutcomeRecorded(outcome: Outcome) {
        assertThatMetric(CompleteYourCartOutcomeMetric).withLabels(OUTCOME withValue outcome).hasCountOf(1)
        Outcome.entries.filterNot { it == outcome }.forEach {
            assertThatMetric(CompleteYourCartOutcomeMetric).withLabels(OUTCOME withValue it).recordedNoMetrics()
        }
    }

    private fun assertNoOutcomeRecorded() {
        assertThatMetric(CompleteYourCartOutcomeMetric).withLabels(OUTCOME.withAnyValue).recordedNoMetrics()
    }

    private fun stubResolver(result: CartRecommendations) {
        every {
            cartRecommendationResolver.resolve(
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
                requestId = REQUEST_ID,
                maxNumResults = 50,
            )
        } returns result
    }

    /** Stubs the full happy path, so a `null` from `update` is the guard under test, not an absent stub. */
    private fun stubResolvedRecommendations(): List<ProductForEnrichment> {
        val products = List(4) { ProductForEnrichment(token = Token.generate<PRODUCT>(), impressionId = "cand-$it") }
        stubResolver(
            CartRecommendations.Resolved(
                recommendedProducts = products.map { it.toProto() },
                settingsToAssignOnView = listOf("some_search_setting"),
            ),
        )
        every { shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken) } returns true
        return products
    }

    private fun fakeData(count: Int = 2): CartDetailsPageCompleteYourCartSduiData {
        return CartDetailsPageCompleteYourCartSduiData(
            recommenderClassName = recommender.getRecommenderClassName(),
            onClickEventName = CHECKOUT_BRAND_COMPLETE_YOUR_CART_PRODUCTS,
            recoveryKeys = List(count) {
                ProductForEnrichment(token = Token.generate<PRODUCT>(), impressionId = "cand-$it")
            },
            brandPagePath = "/brand/${brandToken.id}",
            showVerticalImagery = null,
        )
    }

    private fun fakeReorderSduiData(recoveryKeys: List<ProductForEnrichment>): CartDetailsPageReorderSduiData {
        return CartDetailsPageReorderSduiData(
            recommenderClassName = "CartDetailsPageReorderSduiProducerRecommender",
            onClickEventName = CHECKOUT_BRAND_REORDER_PRODUCTS,
            recoveryKeys = recoveryKeys,
            brandPagePath = "/brand/${brandToken.id}?reorder=true&scrollToGrid=true",
            showVerticalImagery = null,
        )
    }

    /** A real [TileBatch] resolving exactly [resolvedProducts], keyed by their productCandidateId. */
    private fun fakeBatch(resolvedProducts: List<ProductForEnrichment>): TileBatch {
        return TileBatch.build(
            leanProductTilesByImpressionId = resolvedProducts.associate { rpc ->
                rpc.impressionId!! to LeanProductTile(product = LeanProductTile.LeanProduct(token = rpc.token.id))
            },
            leanProductTileBrands = mapOf(),
            quickAddProductTilesByToken = mapOf(),
            brandTilesByToken = mapOf(),
            layoutBrandsByToken = mapOf(),
            brandReviewSummaries = mapOf(),
            insightTilesByToken = mapOf(),
            flashSaleTilesByToken = mapOf(),
            categoryTilesMap = mapOf(),
            imageFanTilesMap = mapOf(),
        )
    }

    private fun compilerContext(
        identifier: String? = CartDetailsLayoutCompiler.buildIdentifier(retailerToken, brandToken),
        withRetailerToken: Boolean = true,
        activeCartToken: String? = cartToken.id,
    ): UnimplementedLayoutCompilerContext {
        // Named distinctly: unqualified `retailerToken` inside the anonymous subclass below would
        // shadow-resolve to the base class's own field, not this one.
        val testRetailerToken = retailerToken
        val sessionDataMock = mockk<SessionData>()
        every { sessionDataMock.retailerToken } returns if (withRetailerToken) testRetailerToken else null
        every { sessionDataMock.isEmployeeImpersonating } returns false
        val ctx = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = sessionDataMock
            override val retailerTokenOptional: Token<RETAILER>? = if (withRetailerToken) testRetailerToken else null
            override val retailer: LayoutRetailer? = LayoutRetailer(
                token = testRetailerToken.id,
                activeCartToken = activeCartToken,
                countryCode = "USA",
            )
        }
        ctx.setRequestId(REQUEST_ID)
        if (identifier != null) {
            ctx.setIdentifier(identifier)
        }
        return ctx
    }
}
