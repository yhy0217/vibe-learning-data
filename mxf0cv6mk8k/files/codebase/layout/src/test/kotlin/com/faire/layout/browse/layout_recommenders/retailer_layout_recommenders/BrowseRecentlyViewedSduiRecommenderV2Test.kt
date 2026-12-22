package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.browse.algotorial.NavigationTreeNodeAlgotorialTriggerCache
import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER
import com.faire.browse.algotorial.structures.ComponentConfiguration
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.category.CategoryPathIdentifiers.VALENTINES_DAY_SHOP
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
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.recommendations.sdui.RecommenderProductTileTestFactory
import com.faire.layout.recommendations.sdui.RenderableProductTileAdaptorResolverMock
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.UnimplementedLayoutCalculatorContext
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "browse_test_hub"

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class BrowseRecentlyViewedSduiRecommenderV2Test {
    private val browseConfigFetcher = mockk<BrowseConfigFetcher>()
    private val genericProductTokenRecommenderFactory = mockk<GenericRecommender.Factory<Token<PRODUCT>>>()
    private val navigationTreeNodeAlgotorialTriggerCache = mockk<NavigationTreeNodeAlgotorialTriggerCache>()
    private val browseExperienceChecker = mockk<BrowseExperienceChecker>()
    private val stringTranslator = mockk<StringTranslator>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val renderableTileAdaptorResolverMock =
        RenderableProductTileAdaptorResolverMock(ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005)
    private val settings = mockk<Settings>()

    private val recommender = BrowseRecentlyViewedSduiRecommenderV2(
        browseConfigFetcher = browseConfigFetcher,
        genericProductTokenRecommenderFactory = genericProductTokenRecommenderFactory,
        navigationTreeNodeAlgotorialTriggerCache = navigationTreeNodeAlgotorialTriggerCache,
        browseExperienceChecker = browseExperienceChecker,
        stringTranslator = stringTranslator,
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
            ),
        ),
        genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
        renderableTileAdaptorResolver = renderableTileAdaptorResolverMock.resolver,
        settings = settings,
    )

    @BeforeEach
    fun setUp() {
        mockkStatic("com.faire.recommendations.LayoutRecommenderRetailerExtensionsKt")
        every { RecommenderRetailer.fromLayoutRetailer(any()) } returns mockk(relaxed = true)
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every { requestInformationProvider.getIfInScope() } returns null
        every { settings.get(any<RetailerSessionData>(), SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027) } returns false
        RecommenderProductTileTestFactory.stubUrlFactory(urlFactoryBuilderProvider)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic("com.faire.recommendations.LayoutRecommenderRetailerExtensionsKt")
    }

    @Test
    fun `generate persists one product carousel per registered browse path`() {
        val productTokens = listOf(Token.generate<PRODUCT>(), Token.generate<PRODUCT>())
        every {
            navigationTreeNodeAlgotorialTriggerCache.getAllNavigationTreeNodeAlgotorialTriggers()
        } returns mapOf(PATH_IDENTIFIER to setOf(AlgotorialTriggerKey.BROWSE_TEST_HUB))
        every {
            browseConfigFetcher.getRecommendation<Token<PRODUCT>>(
                audience = any(),
                browseIdentifier = PATH_IDENTIFIER,
                componentIdentifier = BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER,
                genericRecommenderFactory = any(),
            )
        } returns productTokens

        val data = recommender.generate(calculatorContext(), "r_123")!!.single()
        assertThat(data.identifier).isEqualTo("r_123")
        assertThat(data.secondaryIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(data.type).isEqualTo(ComponentType.PRODUCT_TILE_CAROUSEL)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens.map { it.id }.map { it.toToken() })
    }

    @Test
    fun `generate skips browse paths where the carousel is not configured or has no products`() {
        every {
            navigationTreeNodeAlgotorialTriggerCache.getAllNavigationTreeNodeAlgotorialTriggers()
        } returns mapOf(PATH_IDENTIFIER to setOf(AlgotorialTriggerKey.BROWSE_TEST_HUB))
        // getRecommendation returns null for paths where the recently-viewed component is not
        // configured in the algotorial page (or resolves to no products).
        every {
            browseConfigFetcher.getRecommendation<Token<PRODUCT>>(
                audience = any(),
                browseIdentifier = PATH_IDENTIFIER,
                componentIdentifier = BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER,
                genericRecommenderFactory = any(),
            )
        } returns null

        assertThat(recommender.generate(calculatorContext(), "r_123")).isEmpty()
    }

    @Test
    fun `generate returns null when there is no retailer token`() {
        assertThat(recommender.generate(calculatorContext(retailerToken = null), "r_123")).isNull()
    }

    @Test
    fun `update returns null when the browse path is not eligible`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns false

        assertThat(recommender.update(compilerContext(), sduiData())).isNull()
    }

    @Test
    fun `update returns null when the retailer is in the seasonal hub product search treatment`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns true
        every { settings.get(any<RetailerSessionData>(), SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027) } returns true

        assertThat(recommender.update(compilerContext(), sduiData())).isNull()
    }

    @Test
    fun `update returns null on Valentines Day Shop even when the setting is control`() {
        every { browseExperienceChecker.isEligible(any(), VALENTINES_DAY_SHOP) } returns true
        every { settings.get(any<RetailerSessionData>(), SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027) } returns false

        assertThat(
            recommender.update(
                compilerContext(pathIdentifier = VALENTINES_DAY_SHOP),
                sduiData().copy(secondaryIdentifier = VALENTINES_DAY_SHOP),
            ),
        ).isNull()
    }

    @Test
    fun `update still renders for a logged-out session without reading the seasonal hub setting`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns true
        every {
            browseConfigFetcher.getComponentConfig(any(), PATH_IDENTIFIER, BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER)
        } returns ComponentConfiguration()
        every {
            stringTranslator.get("layout.category_page_holiday_shop_c1.jump_back_in_main_text")
        } returns "Recently viewed"

        val loggedOutSession = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val updated = recommender.update(compilerContext(session = loggedOutSession), sduiData())

        assertThat(updated).isNotNull()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027) }
    }

    @Test
    fun `update returns null when there is no algotorial component config`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns true
        every {
            browseConfigFetcher.getComponentConfig(any(), PATH_IDENTIFIER, BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER)
        } returns null

        assertThat(recommender.update(compilerContext(), sduiData())).isNull()
    }

    @Test
    fun `update resolves the onClickEventName and title`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns true
        every {
            browseConfigFetcher.getComponentConfig(any(), PATH_IDENTIFIER, BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER)
        } returns ComponentConfiguration()
        every {
            stringTranslator.get("layout.category_page_holiday_shop_c1.jump_back_in_main_text")
        } returns "Recently viewed"
        val data = sduiData()

        val updated = recommender.update(compilerContext(platform = WEB), data)!!

        assertThat(updated.onClickEventName).isEqualTo("browse_recently_viewed_recommender_browse_test_hub_web")
        assertThat(updated.mainText).isEqualTo("Recently viewed")
        assertThat(updated.recoveryKeys).isEqualTo(data.recoveryKeys)
    }

    @Test
    fun `update prefers the algotorial component config onClickEventName and title override`() {
        every { browseExperienceChecker.isEligible(any(), PATH_IDENTIFIER) } returns true
        every {
            browseConfigFetcher.getComponentConfig(any(), PATH_IDENTIFIER, BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER)
        } returns ComponentConfiguration(
            mainTextTranslationString = "custom.title.key",
            descriptionTextTranslationString = "custom.description.key",
            onClickEventName = "custom_on_click",
        )
        every { stringTranslator.get("custom.title.key") } returns "Custom title"
        every { stringTranslator.get("custom.description.key") } returns "Custom description"

        val updated = recommender.update(compilerContext(platform = WEB), sduiData())!!

        assertThat(updated.onClickEventName).isEqualTo("custom_on_click")
        assertThat(updated.mainText).isEqualTo("Custom title")
        assertThat(updated.descriptionText).isEqualTo("Custom description")
    }

    @Test
    fun `convert builds a titled product carousel through the shared product carousel builder`() {
        val data = convertibleData()

        val component = recommender
            .convert(
                compilerContext(platform = WEB),
                data,
                RecommenderProductTileTestFactory.recoveredProductBatch(data.recoveryKeys),
            )
            .single()

        assertThat(component.carouselComponent!!.title?.text).isEqualTo("Recently viewed")
        assertThat(component.loggingData?.componentName)
            .isEqualTo("browse_recently_viewed_recommender_browse_test_hub_web")
        assertThat(component.carouselComponent!!.tiles).hasSize(data.recoveryKeys.size)
    }

    @Test
    fun `convert keeps the legacy tile shape when the category renderable tile gate is off`() {
        val data = convertibleData()

        val component = recommender
            .convert(
                compilerContext(platform = WEB),
                data,
                RecommenderProductTileTestFactory.recoveredProductBatch(data.recoveryKeys),
            )
            .single()

        RecommenderProductTileTestFactory.assertTileCountWithNoRenderableProductTiles(
            tiles = component.carouselComponent!!.tiles,
            expectedTileCount = data.recoveryKeys.size,
        )
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts).isEmpty()
    }

    @Test
    fun `convert emits renderable product tiles with logging data when the category renderable tile gate is on`() {
        renderableTileAdaptorResolverMock.enable()
        val data = convertibleData()

        val component = recommender
            .convert(
                compilerContext(platform = WEB),
                data,
                RecommenderProductTileTestFactory.recoveredProductBatch(data.recoveryKeys),
            )
            .single()

        RecommenderProductTileTestFactory.assertTilesAreRenderableWithLoggingDataInProductTokenOrder(
            tiles = component.carouselComponent!!.tiles,
            expectedProductTokens = data.recoveryKeys.map { it.token.id },
        )
        assertThat(renderableTileAdaptorResolverMock.capturedAdaptorContexts.map { it.variant })
            .containsOnly(DISCOVERY_TILE)
    }

    @Test
    fun `convert emits renderable product tiles for a logged-out session when the category renderable tile gate is on`() {
        renderableTileAdaptorResolverMock.enable()
        val data = convertibleData()
        val loggedOutSession = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val component = recommender
            .convert(
                compilerContext(platform = WEB, session = loggedOutSession),
                data,
                RecommenderProductTileTestFactory.recoveredProductBatch(data.recoveryKeys),
            )
            .single()

        RecommenderProductTileTestFactory.assertTilesAreRenderableWithLoggingDataInProductTokenOrder(
            tiles = component.carouselComponent!!.tiles,
            expectedProductTokens = data.recoveryKeys.map { it.token.id },
        )
    }

    @Test
    fun `convert does not read the category renderable tile gate on the legacy endpoint path`() {
        renderableTileAdaptorResolverMock.enable()
        val context = compilerContext(platform = WEB).setConvertToLegacyLayoutElementComponents(true)

        val component = recommender.convert(context, convertibleData(), TileBatch.EMPTY).single()

        assertThat(component.layoutElement).isNotNull()
        renderableTileAdaptorResolverMock.verifyGateNeverRead()
    }

    @Test
    fun `convert builds an enriched LayoutElement component on the legacy endpoint path`() {
        val context = compilerContext(platform = WEB).setConvertToLegacyLayoutElementComponents(true)
        val data = sduiData().copy(
            onClickEventName = "browse_recently_viewed_recommender_browse_test_hub_web",
            mainText = "Recently viewed",
            descriptionText = "Pick up where you left off",
        )
        val brand = LeanProductTile.Brand(token = "b_123", name = "Test Brand")
        val batch = mockk<TileBatch>()
        every { batch.recoverProductTiles(data.recoveryKeys) } returns data.recoveryKeys.associateWith { rpc ->
            EnrichedProductTile(
                productTile = ProductTileData(product = ProductTileData.Product(token = rpc.token.id)),
                brand = brand,
                quickAddProductTile = null,
            )
        }

        val component = recommender.convert(context, data, batch).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.type).isEqualTo(LayoutElement.Type.PRODUCT_TILE_CAROUSEL)
        assertThat(layoutElement.placement).isEqualTo(LayoutElement.Placement.BELOW_BREADCRUMB)
        assertThat(layoutElement.platform).isEqualTo(WEB)
        assertThat(layoutElement.categoryPageIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(layoutElement.retailerIdentifier).isEqualTo("r_123")
        assertThat(layoutElement.mainText).isEqualTo("Recently viewed")
        assertThat(layoutElement.descriptionText).isEqualTo("Pick up where you left off")
        assertThat(layoutElement.onClickEventName).isEqualTo("browse_recently_viewed_recommender_browse_test_hub_web")
        assertThat(layoutElement.recommenderClassName).isEqualTo("BrowseRecentlyViewedSduiRecommenderV2")
        // The container-definition mapping has no entry for algotorial-derived browse event names, so
        // the definition itself is null — matching the legacy BrowseLayoutRefiner output exactly.
        assertThat(layoutElement.loggingData).isNotNull()
        assertThat(layoutElement.tokens).containsExactlyElementsOf(data.recoveryKeys.mapNotNull { it.token }.map { it.id })
        assertThat(layoutElement.layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token })
            .containsExactlyElementsOf(data.recoveryKeys.mapNotNull { it.token }.map { it.id })
    }

    @Test
    fun `convert omits layoutElementData but keeps tokens when the batch has no tiles on the legacy endpoint path`() {
        val context = compilerContext(platform = WEB).setConvertToLegacyLayoutElementComponents(true)
        val data = sduiData().copy(
            onClickEventName = "browse_recently_viewed_recommender_browse_test_hub_web",
            mainText = "Recently viewed",
        )

        val component = recommender.convert(context, data, TileBatch.EMPTY).single()

        val layoutElement = component.layoutElement!!
        assertThat(layoutElement.tokens).containsExactlyElementsOf(data.recoveryKeys.mapNotNull { it.token }.map { it.id })
        assertThat(layoutElement.layoutElementData).isEmpty()
    }

    private fun sduiData(): BrowseRecentlyViewedSduiDataV2 = BrowseRecentlyViewedSduiDataV2(
        recommenderClassName = "BrowseRecentlyViewedSduiRecommenderV2",
        identifier = "r_123",
        secondaryIdentifier = PATH_IDENTIFIER,
        recoveryKeys = listOf(Token.generate<PRODUCT>(), Token.generate<PRODUCT>())
            .map { ProductForEnrichment(token = it) },
    )

    private fun convertibleData(): BrowseRecentlyViewedSduiDataV2 = sduiData().copy(
        onClickEventName = "browse_recently_viewed_recommender_browse_test_hub_web",
        mainText = "Recently viewed",
    )

    private fun calculatorContext(
        retailerToken: Token<RETAILER>? = "r_123".toToken<RETAILER>(),
    ): UnimplementedLayoutCalculatorContext =
        object : UnimplementedLayoutCalculatorContext() {
            override val retailer: LayoutRetailer = mockk(relaxed = true)
        }.apply { setRetailerToken(retailerToken) }

    private fun compilerContext(
        platform: Platform = WEB,
        session: SessionData = mockk<RetailerSessionData>(relaxed = true),
        pathIdentifier: String = PATH_IDENTIFIER,
    ): UnimplementedLayoutCompilerContext =
        object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val navigationTree: CategoryTree = mockk(relaxed = true)
            override val retailerTokenOptional: Token<RETAILER> = "r_123".toToken()
        }.apply {
            setRequestId("test-request")
            setSecondaryIdentifier(pathIdentifier)
            setPlatform(platform)
        }
}
