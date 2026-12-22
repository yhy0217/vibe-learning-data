package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SelectedProduct
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_CONFIG
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.homepage.CriticalRestocksSduiRecommender.Companion.CAROUSEL_COMPONENT_ID
import com.faire.layout.homepage.CriticalRestocksSduiRecommender.Companion.CAROUSEL_COMPONENT_NAME
import com.faire.layout.homepage.CriticalRestocksSduiRecommender.Companion.SPACER_COMPONENT_NAME
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductCarouselBuilder
import com.faire.layout.recommendations.sdui.testRecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RankingCandidateDebugInfo
import com.faire.proto.data.RankingCandidateDebugStepInfo
import com.faire.proto.data.Tile.ProductTileVariant.CONDENSED
import com.faire.proto.data.Version
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.HomePageSetting.HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val SCORES_COMPUTED_AT = DateTime.parse("2026-10-21T00:00:00Z")
private val RENDER_GATE = CriticalRestocksThresholds().renderGate

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksSduiRecommenderTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val requestInformation = mockk<RequestInformation>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val settings = mockk<Settings>()
    private val sessionData = mockk<SessionData>(relaxed = true)
    private val candidatesEventRecorder = mockk<CriticalRestocksCandidatesEventRecorder>(relaxed = true)
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
    private val recommender = CriticalRestocksSduiRecommender(
        productCarouselBuilder = testRecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = actionScopedRequestInformation,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
        ),
        stringTranslator = stringTranslator,
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
        candidatesEventRecorder = candidatesEventRecorder,
        renderableTileAdaptorResolver = renderableTileAdaptorResolver,
    )

    private val testRetailerToken: Token<RETAILER> = "r_test".toToken()
    private val productTokens = (1..8).map { "p_$it".toToken<PRODUCT>() }
    private val brandTokens = productTokens.associateWith { Token.generate<BRAND>() }
    init {
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.isAndroidApp } returns false
        every { stringTranslator.get("layout.critical_restocks.title") } returns "Your bestsellers are running low"
        every { stringTranslator.get("layout.server_driven_ui.shop_all") } returns "Shop all"
        every { settings.get(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG) } returns CriticalRestocksThresholds().toConfig()
        every { sessionData.retailerToken } returns testRetailerToken
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns null
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product!!.token),
            )
        }
    }

    @Test
    fun `produces returns null when the selection is suppressed`() {
        assertThat(recommender.produces(compilerContext(), Result.success(Suppressed(BELOW_GATE)))).isNull()
    }

    @Test
    fun `produces returns null when the selection failed`() {
        val failed = Result.failure<Selected?>(IllegalStateException("boom"))

        assertThat(recommender.produces(compilerContext(), failed)).isNull()
    }

    @Test
    fun `produces returns null when nothing was selected for this request`() {
        assertThat(recommender.produces(compilerContext(), Result.success(null))).isNull()
    }

    @Test
    fun `produces stores the gated selection`() {
        val data = recommender.produces(compilerContext(), Result.success(treatmentSelection()))
            as CriticalRestocksSduiData

        assertThat(data.arm).isEqualTo(Arm.TREATMENT)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
        assertThat(data.dueFinalByProductToken).isEqualTo(expectedDueFinalByToken())
        assertThat(data.dlv2ScoreByProductToken).isEqualTo(expectedDlv2ScoreByToken())
        assertThat(data.dueScoresComputedAt).isEqualTo(SCORES_COMPUTED_AT)
    }

    @Test
    fun `produces keeps the ranking steps of the selected products`() {
        val debugInfo = rankingDebugInfo(position = 1)
        val products = treatmentSelection().products
        val selection = treatmentSelection().copy(
            products = listOf(products[0].copy(rankingDebugInfo = debugInfo)) + products.drop(1),
        )

        val data = recommender.produces(compilerContext(), Result.success(selection)) as CriticalRestocksSduiData

        assertThat(data.rankingDebugInfoByProductToken).isEqualTo(mapOf(productTokens[0].id to debugInfo))
    }

    @Test
    fun `recovered tiles carry their ranking steps with the rendered position`() {
        val data = treatmentData().copy(
            rankingDebugInfoByProductToken = mapOf(
                productTokens[1].id to rankingDebugInfo(position = 1),
                productTokens[3].id to rankingDebugInfo(position = 3),
            ),
        )
        val recoverable = productTokens.filterNot { it == productTokens[0] }

        val tiles = data.recoverOrderedProductTiles(compilerContext(), batchRecovering(recoverable))

        val stepsByToken = tiles.associate { tile ->
            tile.productTile.product!!.token to tile.productTile.retrievalAndRankingDebugInfo?.rankingDebugInfo?.steps
        }
        assertThat(stepsByToken[productTokens[1].id]).containsExactly(
            ProductTileData.RankingDebugStep(name = "dlv2", positionAfterStep = 1, scoreAfterStep = 0.5),
            ProductTileData.RankingDebugStep(name = "rendered", positionAfterStep = 0, scoreAfterStep = 0.5),
        )
        assertThat(stepsByToken[productTokens[3].id]).containsExactly(
            ProductTileData.RankingDebugStep(name = "dlv2", positionAfterStep = 3, scoreAfterStep = 0.5),
            ProductTileData.RankingDebugStep(name = "rendered", positionAfterStep = 2, scoreAfterStep = 0.5),
        )
        assertThat(stepsByToken.filterKeys { it !in setOf(productTokens[1].id, productTokens[3].id) }.values)
            .hasSize(5)
            .containsOnlyNulls()
    }

    @Test
    fun `the treatment carousel tiles expose the ranking steps to the debug overlay`() {
        stubProductPageUrls()
        val data = treatmentData().copy(
            rankingDebugInfoByProductToken = mapOf(productTokens[0].id to rankingDebugInfo(position = 0)),
        )

        val tiles = recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys))
            .single().carouselComponent!!.tiles

        assertThat(tiles.first().productTile!!.product!!.retrievalAndRankingDebugInfo!!.rankingDebugInfo)
            .isEqualTo(rankingDebugInfo(position = 0))
        assertThat(tiles.drop(1)).allSatisfy { assertThat(it.productTile!!.product!!.retrievalAndRankingDebugInfo).isNull() }
    }

    @Test
    fun `recovered tiles keep the ranking steps unchanged when nothing was dropped`() {
        val debugInfo = rankingDebugInfo(position = 2)
        val data = treatmentData().copy(rankingDebugInfoByProductToken = mapOf(productTokens[2].id to debugInfo))

        val tiles = data.recoverOrderedProductTiles(compilerContext(), batchRecovering(productTokens))

        assertThat(tiles[2].productTile.retrievalAndRankingDebugInfo?.rankingDebugInfo?.steps).containsExactly(
            ProductTileData.RankingDebugStep(name = "dlv2", positionAfterStep = 2, scoreAfterStep = 0.5),
        )
    }

    @Test
    fun `produces stores control with the same products so both arms are filtered alike`() {
        val data = recommender.produces(compilerContext(), Result.success(treatmentSelection().copy(arm = Arm.CONTROL)))
            as CriticalRestocksSduiData

        assertThat(data.arm).isEqualTo(Arm.CONTROL)
        assertThat(data.recoveryKeys.map { it.token }).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `convert emits only the assign-on-view spacer for control`() {
        val data = controlData()
        val components = recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys))

        val spacer = components.single()
        assertThat(spacer.spacerComponent).isNotNull()
        assertThat(spacer.loggingData!!.componentName).isEqualTo(SPACER_COMPONENT_NAME)
        assertThat(spacer.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119.name)
    }

    @Test
    fun `convert emits only the treatment carousel`() {
        stubProductPageUrls()

        with(convertTreatment(LayoutElement.Platform.WEB).single()) {
            assertThat(id).isEqualTo(CAROUSEL_COMPONENT_ID)
            assertThat(loggingData!!.componentName).isEqualTo(CAROUSEL_COMPONENT_NAME)
            assertThat(carouselComponent!!.title?.text).isEqualTo("Your bestsellers are running low")
            assertThat(carouselComponent!!.subTitle).isNull()
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.variant }).hasSize(8).containsOnly(CONDENSED)
        }
    }

    @Test
    fun `treatment carousel keeps legacy tiles when the home renderable tile gate is off`() {
        stubProductPageUrls()
        val tiles = convertTreatment(LayoutElement.Platform.WEB).single().carouselComponent!!.tiles

        assertThat(tiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }
        verify(exactly = 0) { renderableTileAdaptor.adapt(any(), any()) }
    }

    @Test
    fun `treatment carousel emits renderable product tiles when the home renderable tile gate is on`() {
        enableRenderableTile()
        stubProductPageUrls()
        val tiles = convertTreatment(LayoutElement.Platform.WEB).single().carouselComponent!!.tiles

        assertThat(tiles).allSatisfy { assertThat(it.productTile).isNull() }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .isEqualTo(productTokens.map { it.id })
    }

    @Test
    fun `treatment carousel hands the condensed variant to the renderable tile adaptor on the app`() {
        enableRenderableTile()
        every { requestInformation.isMobileApp } returns true
        stubProductPageUrls()
        convertTreatment(LayoutElement.Platform.APP)

        verify(exactly = productTokens.size) {
            renderableTileAdaptor.adapt(any(), match { it.variant == CONDENSED && it.isMobileApp })
        }
    }

    @Test
    fun `control does not resolve the home renderable tile gate`() {
        val data = controlData()
        recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys))

        verify(exactly = 0) {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `the treatment carousel uses the homepage product carousel style`(isMobileApp: Boolean) {
        every { requestInformation.isMobileApp } returns isMobileApp
        stubProductPageUrls()
        val platform = if (isMobileApp) LayoutElement.Platform.APP else LayoutElement.Platform.WEB

        assertHomepageProductCarousel(convertTreatment(platform).single(), isMobileApp, hasCta = true)
    }

    @Test
    fun `the carousel assigns the tile width setting on view`() {
        stubProductPageUrls()
        val carousel = convertTreatment(LayoutElement.Platform.WEB).single()

        assertThat(carousel.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(RESPONSIVE_MOBILE_TILE_WIDTH_260306.name)
    }

    @Test
    fun `the treatment carousel assigns the experiment on view`() {
        stubProductPageUrls()
        val carousel = convertTreatment(LayoutElement.Platform.WEB).single()

        assertThat(carousel.onView.mapNotNull { it.assignSetting?.settingName })
            .contains(HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119.name)
    }

    @Test
    fun `web Shop all links to the unfiltered reorder hub`() {
        stubProductPageUrls()
        val ctaButton = convertTreatment(LayoutElement.Platform.WEB).single().carouselComponent!!.ctaButton!!

        assertThat(ctaButton.text).isEqualTo("Shop all")
        assertThat(ctaButton.onClick.single().navigate!!.link).isEqualTo("/reorder")
    }

    @Test
    fun `android versions without the reorder deep link omit Shop all`() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isAndroidApp } returns true
        every { requestInformation.isAppVersionAtLeast(any<Version>()) } returns false
        stubProductPageUrls()
        val carousel = convertTreatment(LayoutElement.Platform.APP).single()

        assertThat(carousel.carouselComponent!!.ctaButton).isNull()
    }

    @Test
    fun `android versions with the reorder deep link show the Shop all arrow`() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.isAndroidApp } returns true
        every { requestInformation.isAppVersionAtLeast(Version(major = 26, minor = 42, patch = 0)) } returns true
        stubProductPageUrls()
        val ctaButton = convertTreatment(LayoutElement.Platform.APP).single().carouselComponent!!.ctaButton!!

        assertThat(ctaButton.iconAndText!!.icon!!.type).isEqualTo(FaireIcon.Type.ARROW)
        assertThat(ctaButton.onClick.single().navigate!!.link).isEqualTo("/reorder")
    }

    @Test
    fun `iOS Shop all is an arrow`() {
        every { requestInformation.isMobileApp } returns true
        stubProductPageUrls()
        val ctaButton = convertTreatment(LayoutElement.Platform.APP).single().carouselComponent!!.ctaButton!!

        with(ctaButton.iconAndText!!) {
            assertThat(text).isEmpty()
            assertThat(icon!!.type).isEqualTo(FaireIcon.Type.ARROW)
        }
    }

    @Test
    fun `iOS Shop all links to the unfiltered reorder hub`() {
        every { requestInformation.isMobileApp } returns true
        stubProductPageUrls()
        val carousel = convertTreatment(LayoutElement.Platform.APP).single()

        assertThat(carousel.carouselComponent!!.ctaButton!!.onClick.single().navigate!!.link)
            .isEqualTo("/reorder")
    }

    @Test
    fun `treatment emits nothing when fewer tiles than the render gate recover`() {
        val data = treatmentData()

        assertThat(recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys, recovered = RENDER_GATE - 1)))
            .isEmpty()
    }

    @Test
    fun `treatment renders at exactly the render gate of recovered tiles`() {
        stubProductPageUrls()
        val data = treatmentData()

        assertThat(recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys, recovered = RENDER_GATE)))
            .hasSize(1)
    }

    @Test
    fun `treatment emits nothing when every recovered tile is from one brand`() {
        val brand = Token.generate<BRAND>()
        val data = treatmentData().copy(brandTokenByProductToken = productTokens.associate { it.id to brand })

        assertThat(recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys, recovered = RENDER_GATE)))
            .isEmpty()
        verify(exactly = 0) { candidatesEventRecorder.record(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `six recovered tiles across two brands render with the per-brand cap backfilled`() {
        stubProductPageUrls()
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val brands = productTokens.mapIndexed { index, token -> token.id to if (index == 5) brandB else brandA }.toMap()
        val data = treatmentData().copy(brandTokenByProductToken = brands)
        val context = compilerContext()

        val components = recommender.convert(context, data, batchReturning(data.recoveryKeys, recovered = 6))

        assertThat(components).hasSize(1)
        assertThat(context.getEffectiveRecoveryKeys(data).map { it.token.id })
            .containsExactly("p_1", "p_2", "p_6", "p_3", "p_4", "p_5")
    }

    @Test
    fun `a dropped tile that leaves one brand emits nothing`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val brands = productTokens.mapIndexed { index, token -> token.id to if (index == 6) brandB else brandA }.toMap()
        val data = treatmentData().copy(brandTokenByProductToken = brands)

        val components = recommender.convert(compilerContext(), data, batchRecovering(productTokens - productTokens[6]))

        assertThat(components).isEmpty()
    }

    @Test
    fun `convert records the products the carousel would show for control`() {
        val data = controlData()
        recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys))

        verify {
            candidatesEventRecorder.record(
                sessionData = sessionData,
                requestId = "test-request",
                arm = Arm.CONTROL,
                productTokens = data.recoveryKeys.map { it.token.id },
                dueScores = productTokens.indices.map { dueFinalAt(it) },
                dueScoresComputedAt = SCORES_COMPUTED_AT,
                brandTokens = productTokens.map { brandTokens.getValue(it).id },
                dlv2Scores = productTokens.indices.map { dlv2ScoreAt(it) },
            )
        }
    }

    @Test
    fun `convert records no products when fewer tiles than the render gate recover`() {
        val data = controlData()
        recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys, recovered = RENDER_GATE - 1))

        verify(exactly = 0) {
            candidatesEventRecorder.record(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `control emits nothing when fewer tiles than the render gate recover`() {
        val data = controlData()

        assertThat(recommender.convert(compilerContext(), data, batchReturning(data.recoveryKeys, recovered = RENDER_GATE - 1)))
            .isEmpty()
    }

    @Test
    fun `a dropped tile in the first six does not pull a tile above its brand's cap`() {
        stubProductPageUrls()
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val brandC = Token.generate<BRAND>()
        val brandD = Token.generate<BRAND>()
        val tiles = listOf(
            "a1" to brandA,
            "a2" to brandA,
            "b1" to brandB,
            "b2" to brandB,
            "c1" to brandC,
            "c2" to brandC,
            "a3" to brandA,
            "a4" to brandA,
            "d1" to brandD,
            "d2" to brandD,
        ).map { (name, brand) -> name.toToken<PRODUCT>() to brand }
        val data = treatmentData().copy(
            recoveryKeys = tiles.map { (token, _) -> ProductForEnrichment(token = token) },
            dueFinalByProductToken = tiles.associate { (token, _) -> token.id to 0.2 },
            brandTokenByProductToken = tiles.associate { (token, brand) -> token.id to brand },
        )
        val context = compilerContext()
        val recoverable = tiles.map { it.first }.filter { it.id !in setOf("c1", "c2") }

        recommender.convert(context, data, batchRecovering(recoverable))

        assertThat(context.getEffectiveRecoveryKeys(data).map { it.token.id })
            .containsExactly("a1", "a2", "b1", "b2", "d1", "d2", "a3", "a4")
    }

    @Test
    fun `tiles that were not dropped keep the selected order`() {
        stubProductPageUrls()
        val data = treatmentData()
        val context = compilerContext()

        recommender.convert(context, data, batchRecovering(productTokens))

        assertThat(context.getEffectiveRecoveryKeys(data)).isEqualTo(data.recoveryKeys)
    }

    private fun treatmentSelection(): Selected {
        return Selected(
            arm = Arm.TREATMENT,
            products = productTokens.mapIndexed { index, token ->
                SelectedProduct(
                    productToken = token,
                    brandToken = brandTokens.getValue(token),
                    dueFinal = dueFinalAt(index),
                    pinned = false,
                    dlv2Score = dlv2ScoreAt(index),
                )
            },
            dueScoresComputedAt = SCORES_COMPUTED_AT,
        )
    }

    private fun treatmentData(): CriticalRestocksSduiData {
        return CriticalRestocksSduiData(
            recommenderClassName = "CriticalRestocksSduiRecommender",
            onClickEventName = CAROUSEL_COMPONENT_NAME,
            recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
            dueFinalByProductToken = expectedDueFinalByToken(),
            brandTokenByProductToken = brandTokens.mapKeys { it.key.id },
            dlv2ScoreByProductToken = expectedDlv2ScoreByToken(),
            dueScoresComputedAt = SCORES_COMPUTED_AT,
            arm = Arm.TREATMENT,
            rankingDebugInfoByProductToken = mapOf(),
        )
    }

    private fun rankingDebugInfo(position: Int): RankingCandidateDebugInfo = RankingCandidateDebugInfo(
        steps = listOf(RankingCandidateDebugStepInfo(name = "dlv2", positionAfterStep = position, scoreAfterStep = 0.5)),
    )

    private fun convertTreatment(platform: LayoutElement.Platform): List<Component> {
        val data = treatmentData()
        return recommender.convert(compilerContext(platform = platform), data, batchReturning(data.recoveryKeys))
    }

    private fun dueFinalAt(index: Int): Double = 0.3 - index * 0.01

    private fun dlv2ScoreAt(index: Int): Double? = if (index % 2 == 0) 0.9 - index * 0.05 else null

    private fun expectedDueFinalByToken(): Map<String, Double> =
        productTokens.mapIndexed { index, token -> token.id to dueFinalAt(index) }.toMap()

    private fun expectedDlv2ScoreByToken(): Map<String, Double> =
        productTokens.mapIndexedNotNull { index, token -> dlv2ScoreAt(index)?.let { token.id to it } }.toMap()

    private fun controlData(): CriticalRestocksSduiData {
        return treatmentData().copy(arm = Arm.CONTROL)
    }

    private fun compilerContext(
        platform: LayoutElement.Platform = LayoutElement.Platform.WEB,
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional: Token<RETAILER> = testRetailerToken
            override val sessionData: SessionData = this@CriticalRestocksSduiRecommenderTest.sessionData
        }.apply {
            setRequestId("test-request")
            setPlatform(platform)
        }
    }

    private fun enableRenderableTile() {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
            )
        } returns renderableTileAdaptor
    }

    private fun stubProductPageUrls() {
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun batchReturning(products: List<ProductForEnrichment>, recovered: Int = products.size): TileBatch =
        batchRecovering(products.take(recovered).map { it.token })

    private fun batchRecovering(recoverable: Collection<Token<PRODUCT>>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(any()) } answers {
            firstArg<List<ProductForEnrichment>>()
                .filter { it.token in recoverable }
                .associateWith { key ->
                    EnrichedProductTile(
                        productTile = ProductTileData(product = ProductTileData.Product(token = key.token.id)),
                        brand = null,
                        quickAddProductTile = null,
                    )
                }
        }
        return batch
    }
}
