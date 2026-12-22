package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.UrlFactory
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.events.EventRecorder
import com.faire.events.ImpressionsRecorder
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.OnViewEventNames
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.Companion.TITLE_STRING_KEY
import com.faire.layout.brand_page.BrandsYouMayLikeRecommendationService.RecommendedProduct
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileProducer
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileResolver
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileServing
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileState
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidate
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidateClient
import com.faire.layout.brand_page.referral_tile.ReferralTileDecision
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.DECISION
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.ENTRY_POINT
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.SOURCE_TYPE
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Labels.VARIANT
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionMetric.Variant
import com.faire.layout.brand_page.referral_tile.ReferralTileDecisionRecorder
import com.faire.layout.brand_page.referral_tile.ReferralTileImageSelector
import com.faire.layout.brand_page.referral_tile.ReferralTilePlacement
import com.faire.layout.brand_page.referral_tile.ReferralTileRowContext
import com.faire.layout.brand_page.referral_tile.ReferralTileRpcCanceledException
import com.faire.layout.brand_page.referral_tile.ReferralTileServingDecision
import com.faire.layout.brand_page.referral_tile.ReferralTileServingFailureLogger
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.layout.brand_page.referral_tile.ReferralTileViewWindow
import com.faire.layout.brand_page.referral_tile.SDUIReferralPromptTileFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilderTestFactory
import com.faire.layout.recommendations.sdui.RecommenderBrandTileResolver
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.RecordClientEventRequest
import com.faire.proto.data.RecordMilestoneAction
import com.faire.proto.data.ReferralCandidate
import com.faire.proto.data.ReferralPromptTile
import com.faire.proto.data.Tile
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.referrals.r2b.R2BOneClickReferralTileArm
import com.faire.referrals.r2b.R2BOneClickReferralTileGate
import com.faire.referrals.r2b.R2BSetting
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CancellationException
import com.faire.layout.LayoutBrandPageSettings as LayoutServiceSetting

private const val COMPONENT_NAME = "web_brand_screen_similar_brands_carousel"
private val ETL_RUN_AT: DateTime = DateTime.parse("2026-10-15T02:00:00Z")
private val ENTITY_TOKEN = Token.generate<BRAND>().id

private class UpstreamNodes(
    val recommendation: BrandPageBrandsYouMayLikeRecommendationProducer,
    val referralTile: BrandPageReferralTileProducer,
)

private class StubReferralTileCandidateClient(
    private val decision: () -> ReferralTileServingDecision?,
) : ReferralTileCandidateClient {
    var calls = 0

    override fun selectTopOne(retailerToken: Token<RETAILER>, userToken: Token<USER>): ReferralTileServingDecision? {
        calls++
        return decision()
    }
}

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class BrandPageBrandsYouMayLikeReferralTileTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val brandTokens = List(5) { Token.generate<BRAND>() }
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val genericServerDrivenLayoutConverter = mockk<GenericServerDrivenLayoutConverter>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val brandTileResolver = RecommenderBrandTileResolver(
        requestInformationProvider = requestInformationProvider,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        navigationResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
    )
    private val peteRequests = mutableListOf<RecordClientEventRequest>()
    private val peteEventRecorder = mockk<EventRecorder> {
        every { recordPeteEvent(any(), any(), false) } answers {
            peteRequests += secondArg<RecordClientEventRequest>()
            true
        }
    }
    private val configVars = mockk<ConfigVars> {
        every { getLong(BackendConfigKey.REFERRAL_CANDIDATE_SERVING_CLIENT_TIMEOUT_MILLIS) } returns 300L
    }
    private val upstreamNodes = mutableMapOf<BrandPageBrandsYouMayLikeSduiRecommender, UpstreamNodes>()
    private val tileFactory = SDUIReferralPromptTileFactory(
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        clock = TestClock(),
    )
    private val imageSelector = mockk<ReferralTileImageSelector> {
        every { select(any()) } returns List(4) { Image(token = "img_$it", url = "https://cdn.faire.com/$it.png") }
    }

    init {
        every { impressionsRecorder.populateImpressionIdsForBrandTiles(any()) } answers {
            firstArg<Collection<BrandTile>>().toList()
        }
        every { genericServerDrivenLayoutConverter.createLayoutElementConversionInput(any(), any()) } answers {
            LayoutElementConversionInput(layoutElement = firstArg())
        }
        every { moneyFormatter.format(any(), any(), any()) } returns "US$1,000"
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private var previousLogLevel = Logger.filterLogLevel

    @BeforeEach
    fun setUpLogging() {
        Logger.setInstances(
            env = null,
            clock = TestClock(),
            gson = null,
            externalLoggerFactories = setOf(TestWarningAppender.getFactory()),
            logMetadataEnhancer = null,
        )
        previousLogLevel = Logger.filterLogLevel
        Logger.filterLogLevel = LogLevel.WARN
        TestWarningAppender.reset()
        ReferralTileServingFailureLogger.clearThrottlers()
    }

    @AfterEach
    fun tearDownLogging() {
        Logger.filterLogLevel = previousLogLevel
        TestWarningAppender.reset()
    }

    @Test
    fun `kill switch off never calls serving, records nothing and leaves the carousel byte-identical`() {
        val client = StubReferralTileCandidateClient { error("serving must not be called") }
        val recommender = recommender(killSwitch = false, arm = null, client = client)

        val data = recommender.resolveUpdatedData(context())!!
        val components = recommender.convert(context(), data, batch())

        assertThat(data.referralTile).isNull()
        assertThat(client.calls).isEqualTo(0)
        assertNoDecisionRecorded()
        assertThat(peteRequests).isEmpty()
        assertCarouselUnchanged(components)
        assertThat(carouselOnView(components)).containsExactly(*baselineOnView().toTypedArray())
    }

    @Test
    fun `a serving error fails closed with no tile, no assign action and an unchanged carousel`() {
        val client = StubReferralTileCandidateClient { error("brands-service unavailable") }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)

        val data = recommender.resolveUpdatedData(context())!!

        assertThat(data.referralTile).isNull()
        assertCarouselUnchanged(recommender.convert(context(), data, batch()))
        assertNoDecisionRecorded()
    }

    @Test
    fun `a serving error logs a warning`() {
        val client = StubReferralTileCandidateClient { error("brands-service unavailable") }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)

        recommender.resolveUpdatedData(context())

        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("R2B referral tile serving failed")
            assertThat(throwable).isInstanceOf(IllegalStateException::class.java)
        }
    }

    @Test
    fun `a canceled referral tile RPC serves nothing without a warning`() {
        val client = StubReferralTileCandidateClient { throw ReferralTileRpcCanceledException(IOException("Canceled")) }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)

        val data = recommender.resolveUpdatedData(context())!!

        assertThat(data.referralTile).isNull()
        assertCarouselUnchanged(recommender.convert(context(), data, batch()))
        assertThat(TestWarningAppender.takeEntries()).isEmpty()
    }

    @Test
    fun `a failed referral tile node logs a warning but a canceled one does not`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
        )

        recommender.resolveUpdatedData(context(), Result.failure(CancellationException()))
        assertThat(TestWarningAppender.takeEntries()).isEmpty()

        recommender.resolveUpdatedData(context(), Result.failure(IllegalStateException("node timed out")))
        assertThat(TestWarningAppender.takeEntries().single().message).isEqualTo("R2B referral tile serving failed")
    }

    @Test
    fun `a failed or timed-out referral tile node leaves the carousel unchanged with no assign action`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
        )
        val failedNode = Result.failure<BrandPageReferralTileServing>(IllegalStateException("node timed out"))

        val data = recommender.resolveUpdatedData(context(), failedNode)!!
        val components = recommender.convert(context(), data, batch())

        assertThat(data.referralTile).isNull()
        assertCarouselUnchanged(components)
        assertThat(carouselOnView(components)).containsExactly(*baselineOnView().toTypedArray())
        assertNoDecisionRecorded()
    }

    @Test
    fun `the referral tile node times out just after the brands client`() {
        val producer = BrandPageReferralTileProducer(
            r2bOneClickReferralTileGate = mockk(),
            referralTileCandidateClient = mockk(),
            configVars = configVars,
        )

        assertThat(producer.timeout).isEqualTo(Duration.ofMillis(500))
    }

    @Test
    fun `the unavailable client serves nothing`() {
        val client = StubReferralTileCandidateClient { null }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)

        val data = recommender.resolveUpdatedData(context())!!

        assertCarouselUnchanged(recommender.convert(context(), data, batch()))
    }

    @Test
    fun `treatment emits a viewport-gated copy per viewport with the tile at its last visible slot`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
        )

        val data = recommender.resolveUpdatedData(context())!!
        val components = recommender.convert(context(), data, batch())

        assertThat(components.map { it.viewports }).containsExactly(
            listOf(WebClientSize.MOBILE),
            listOf(WebClientSize.TABLET),
            listOf(WebClientSize.DESKTOP),
            listOf(WebClientSize.XLARGE_DESKTOP),
        )
        val baselineTiles = baselineCarousel().single().carouselComponent!!.tiles
        components.zip(listOf(1, 3, 4, 5)).forEach { (component, slot) ->
            val tiles = component.carouselComponent!!.tiles
            assertThat(tiles.indexOfFirst { it.referralPromptTile != null }).isEqualTo(slot)
            assertThat(tiles[slot].loggingData?.tilePosition).isEqualTo(slot)
            assertThat(tiles.filter { it.referralPromptTile == null }).containsExactlyElementsOf(baselineTiles)
            assertThat(component.onView).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        }
        val referralTile = components.last().carouselComponent!!.tiles[brandTokens.size]
        val promptTile = referralTile.referralPromptTile!!
        assertThat(promptTile.pinToLastVisibleSlot).isNull()
        assertThat(promptTile.entityToken).isEqualTo(ENTITY_TOKEN)
        with(referralTile.loggingData!!) {
            assertThat(instanceIdentifier).isEqualTo("r2b_referral_tile:$ENTITY_TOKEN")
            assertThat(tilePosition).isEqualTo(brandTokens.size)
        }
        assertThat(referralTile.onView).containsExactly(
            Action(
                recordMilestone = RecordMilestoneAction(
                    milestone = RetailerMilestone.R2B_BYML_REFERRAL_TILE_SEEN,
                    milestoneName = RetailerMilestone.R2B_BYML_REFERRAL_TILE_SEEN.name,
                    frequency = RecordMilestoneAction.MilestoneFrequency.UNTHROTTLED,
                ),
            ),
        )
        assertThat(referralTile.onClick.single().openModal?.openSingleBrandReferralModal?.entityToken)
            .isEqualTo(ENTITY_TOKEN)
        assertDecisionRecorded(ReferralTileDecision.SERVED, Variant.TREATMENT)
        with(peteRequests.single()) {
            assertThat(eventKey).isEqualTo(ReferralTileDecisionRecorder.DECISION_EVENT_KEY)
            assertThat(parameterTokens).containsExactly(
                "test-request",
                "served",
                "BRAND",
                ENTITY_TOKEN,
                "POS_TABLE",
                ETL_RUN_AT.toString(),
                "0",
                "false",
                "${brandTokens.size}",
                brandTokens.joinToString(",") { it.id },
                "3",
                "2",
                "",
            )
        }
    }

    @Test
    fun `every copy holds the same brand tiles in the same order`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        assertThat(components).hasSize(4)
        val brandTilesByCopy = components.map { copy -> copy.carouselComponent!!.tiles.mapNotNull { it.brandTile?.brand } }
        assertThat(brandTilesByCopy.first().map { it.token }).containsExactlyElementsOf(brandTokens.map { it.id })
        assertThat(brandTilesByCopy).containsOnly(brandTilesByCopy.first())
    }

    @ParameterizedTest
    @CsvSource("2", "1")
    fun `mobile places the tile at the 2nd tile whether it shows 2 tiles or 1`(mobileVisibleTileCount: Int) {
        val placement = servedPlacement()
        val brandTiles = immersiveTiles(brandTokens)

        val tiles = placement.place(brandTiles, WebClientSize.MOBILE, mobileVisibleTileCount)

        assertThat(tiles.indexOfFirst { it.referralPromptTile != null }).isEqualTo(1)
        assertThat(tiles[1].loggingData?.tilePosition).isEqualTo(1)
        assertThat(tiles.filter { it.referralPromptTile == null }).containsExactlyElementsOf(brandTiles)
    }

    @ParameterizedTest
    @CsvSource("TABLET, 4, 3", "DESKTOP, 5, 4", "XLARGE_DESKTOP, 6, 5", "TABLET, 1, 0", "XLARGE_DESKTOP, 1, 0")
    fun `wider viewports keep the tile at their last visible slot`(
        viewport: WebClientSize,
        visibleTileCount: Int,
        expectedSlot: Int,
    ) {
        val brandTiles = immersiveTiles(brandTokens)

        val tiles = servedPlacement().place(brandTiles, viewport, visibleTileCount)

        assertThat(tiles.indexOfFirst { it.referralPromptTile != null }).isEqualTo(expectedSlot)
        assertThat(tiles.filter { it.referralPromptTile == null }).containsExactlyElementsOf(brandTiles)
    }

    @Test
    fun `mobile with a single brand puts the tile after it and with none puts it first`() {
        val placement = servedPlacement()

        assertThat(placement.place(immersiveTiles(brandTokens.take(1)), WebClientSize.MOBILE, 1).map { it.referralPromptTile != null })
            .containsExactly(false, true)
        assertThat(placement.place(listOf(), WebClientSize.MOBILE, 1).map { it.referralPromptTile != null })
            .containsExactly(true)
    }

    @Test
    fun `the Slate carousel gets a copy per viewport with the tile at its last visible slot`() {
        every { stringTranslator.get(TITLE_STRING_KEY) } returns "Brands you may like"
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            isSlateCarousel = true,
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        assertThat(components.map { it.viewports }).containsExactly(
            listOf(WebClientSize.MOBILE),
            listOf(WebClientSize.TABLET),
            listOf(WebClientSize.DESKTOP),
            listOf(WebClientSize.XLARGE_DESKTOP),
        )
        assertThat(components).allSatisfy { assertThat(it.carouselComponent!!.itemsPerView).isNotNull() }
        assertThat(components.map { copy -> copy.carouselComponent!!.tiles.indexOfFirst { it.referralPromptTile != null } })
            .containsExactly(1, 3, 4, 5)
    }

    @Test
    @Requirement("BPIS-34")
    fun `on the infinite scroll feed the tile sits at the last visible slot of the wider slide above mobile`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
        )

        val components = recommender.convert(
            feedContext(page = 1),
            recommender.resolveUpdatedData(context())!!,
            batch(brands),
        )

        val carousels = components.mapNotNull { it.carouselComponent }
        assertThat(carousels.map { carousel -> carousel.tiles.indexOfFirst { it.referralPromptTile != null } })
            .containsExactly(1, 4, 5, 6)
    }

    @Test
    fun `withheld_control records the last visible slot of the wider slide on the infinite scroll feed`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
        )
        val data = recommender.resolveUpdatedData(context())!!

        recommender.convert(context(), data, batch(brands))
        recommender.convert(feedContext(page = 1), data, batch(brands))

        assertThat(peteRequests.map { it.parameterTokens[1] to it.parameterTokens[8] })
            .containsExactly("withheld_control" to "5", "withheld_control" to "6")
    }

    @Test
    fun `with fewer brands than a viewport shows, the tile follows the last brand`() {
        val shortList = brandTokens.take(2)
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = shortList,
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch(shortList))

        assertThat(components.map { copy -> copy.carouselComponent!!.tiles.indexOfFirst { it.referralPromptTile != null } })
            .containsExactly(1, 2, 2, 2)
    }

    @Test
    fun `the mobile app never calls serving`() {
        val client = StubReferralTileCandidateClient { served() }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)
        val appContext = context().apply { setPlatform(LayoutElement.Platform.APP) }

        assertThat(
            checkNotNull(upstreamNodes[recommender]).referralTile.produces(appContext, BrandPageCarouselGate.TemplateOnly),
        ).isEqualTo(BrandPageReferralTileServing.NONE)
        assertThat(client.calls).isEqualTo(0)
    }

    @Test
    fun `the in-grid feed serves the tile when BYML is on the page`() {
        val client = StubReferralTileCandidateClient { served() }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)
        val feedContext = feedContext(page = 1)
        val gate = feedGate(catalogTotal = 18L)

        val serving = checkNotNull(upstreamNodes[recommender]).referralTile.produces(feedContext, gate)

        assertThat(serving.state?.arm).isEqualTo(R2BOneClickReferralTileArm.TREATMENT)
        assertThat(client.calls).isEqualTo(1)
    }

    @ParameterizedTest
    @CsvSource("2, 1", "3, 0")
    @Requirement("BPIS-32")
    fun `referral lookup only runs where BYML can render in a 219-product feed`(page: Int, expectedCalls: Int) {
        val client = StubReferralTileCandidateClient { served() }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)
        val feedContext = feedContext(page = page)
        val gate = feedGate(catalogTotal = 219L, pageNumber = page)

        upstreamNodes.getValue(recommender).referralTile.produces(feedContext, gate)

        assertThat(client.calls).isEqualTo(expectedCalls)
    }

    @Test
    fun `control gets no tile, the same assign action and a withheld_control event`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
        )

        val data = recommender.resolveUpdatedData(context())!!
        val components = recommender.convert(context(), data, batch())

        assertThat(components.single().carouselComponent!!.tiles)
            .isEqualTo(baselineCarousel().single().carouselComponent!!.tiles)
        assertThat(carouselOnView(components)).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_CONTROL, Variant.CONTROL)
        with(peteRequests.single().parameterTokens) {
            assertThat(this[1]).isEqualTo("withheld_control")
            assertThat(this[3]).isEqualTo(ENTITY_TOKEN)
            assertThat(this[8]).isEqualTo("${brandTokens.size}")
            assertThat(this[9]).isEqualTo(brandTokens.joinToString(",") { it.id })
        }
    }

    @Test
    fun `the decision event lists the brands of immersive tiles`() {
        val resolver = BrandPageReferralTileResolver(
            sduiReferralPromptTileFactory = tileFactory,
            referralTileDecisionRecorder = ReferralTileDecisionRecorder(peteEventRecorder),
            referralTileImageSelector = imageSelector,
        )
        val tiles = immersiveTiles(brandTokens)
        val state = BrandPageReferralTileState(
            retailerSessionData = mockk(relaxed = true),
            decision = served(),
            arm = R2BOneClickReferralTileArm.CONTROL,
        )

        resolver.recordDecision(context(), state, tiles, xLargeVisibleTileCount = 6)

        with(peteRequests.single().parameterTokens) {
            assertThat(this[8]).isEqualTo("${brandTokens.size}")
            assertThat(this[9]).isEqualTo(brandTokens.joinToString(",") { it.id })
        }
    }

    @ParameterizedTest
    @CsvSource("6, 5", "5, 4")
    fun `a decision that places no tile records the last slot of the XL carousel`(xLargeVisibleTileCount: Int, expectedSlot: Int) {
        val resolver = BrandPageReferralTileResolver(
            sduiReferralPromptTileFactory = tileFactory,
            referralTileDecisionRecorder = ReferralTileDecisionRecorder(peteEventRecorder),
            referralTileImageSelector = imageSelector,
        )
        val state = BrandPageReferralTileState(
            retailerSessionData = mockk(relaxed = true),
            decision = served(),
            arm = R2BOneClickReferralTileArm.CONTROL,
        )

        resolver.recordDecision(
            context = context(),
            state = state,
            carouselTiles = immersiveTiles(brands = List(8) { Token.generate<BRAND>() }),
            xLargeVisibleTileCount = xLargeVisibleTileCount,
        )

        assertThat(peteRequests.single().parameterTokens[8]).isEqualTo("$expectedSlot")
    }

    @Test
    fun `control records the last slot of the standard carousel's 6 XL tiles`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
        )

        recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch(brands))

        assertThat(peteRequests.single().parameterTokens[8]).isEqualTo("5")
    }

    @Test
    fun `control records the last slot of the immersive carousel's 5 XL tiles at bottom and 4 in feed`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val immersiveBrandTilesBuilder = mockk<BrandPageImmersiveBrandTilesBuilder> {
            every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
        }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = immersiveBrandTilesBuilder,
        )
        val data = recommender.resolveUpdatedData(context())!!.copy(products = productsFor(brands.first()))

        recommender.convert(context(), data, batch(brands))
        recommender.convert(feedContext(page = 1), data, batch(brands))

        assertThat(peteRequests.map { it.parameterTokens[8] }).containsExactly("4", "3")
    }

    @Test
    fun `on the infinite scroll feed the immersive carousel keeps the referral tile at the last visible slot for 1, 3, 4, 4 visible tiles`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val immersiveBrandTilesBuilder = mockk<BrandPageImmersiveBrandTilesBuilder> {
            every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
        }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = immersiveBrandTilesBuilder,
        )
        val products = BrandPageBrandsYouMayLikeProducts(
            productsByBrand = mapOf(
                brands.first() to listOf(RecommendedProduct(productToken = Token.generate<PRODUCT>(), image = null)),
            ),
            hydratedProducts = mapOf(),
        )
        val data = recommender.resolveUpdatedData(context())!!.copy(products = products)

        val components = recommender.convert(feedContext(page = 1), data, batch(brands))

        val carousels = components.mapNotNull { it.carouselComponent }
        assertThat(carousels.map { carousel -> carousel.tiles.indexOfFirst { it.referralPromptTile != null } })
            .containsExactly(1, 2, 3, 3)
    }

    @Test
    fun `an immersive carousel carries the immersive referral tile in every viewport copy`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = mockk {
                every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
            },
        )
        val data = recommender.resolveUpdatedData(context())!!.copy(products = productsFor(brands.first()))

        val components = recommender.convert(context(), data, batch(brands))

        assertThat(components).hasSize(4)
        val referralTiles = components.map { copy ->
            copy.carouselComponent!!.tiles.mapNotNull { it.referralPromptTile }.single()
        }
        assertThat(referralTiles.map { it.layout }).containsOnly(ReferralPromptTile.Layout.LAYOUT_IMMERSIVE)
        assertThat(referralTiles.map { it.secondaryImages.size }).containsOnly(3)
        verify(exactly = 1) { imageSelector.select(any()) }
    }

    @Test
    fun `an immersive carousel without four referral tile images shows no referral tile`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = mockk {
                every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
            },
        )
        every { imageSelector.select(any()) } returns null
        val data = recommender.resolveUpdatedData(context())!!.copy(products = productsFor(brands.first()))

        val components = recommender.convert(context(), data, batch(brands))

        assertThat(components).hasSize(4).allSatisfy { copy ->
            assertThat(copy.carouselComponent!!.tiles.mapNotNull { it.referralPromptTile }).isEmpty()
            assertThat(copy.carouselComponent!!.tiles).hasSize(brands.size)
        }
    }

    @Test
    fun `an immersive carousel keeps its brand tiles without a referral tile when the image lookup fails`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = mockk {
                every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
            },
        )
        every { imageSelector.select(any()) } throws IllegalStateException("category tree read timed out")
        val data = recommender.resolveUpdatedData(context())!!.copy(products = productsFor(brands.first()))

        val components = recommender.convert(context(), data, batch(brands))

        assertThat(components).hasSize(4).allSatisfy { copy ->
            assertThat(copy.carouselComponent!!.tiles.mapNotNull { it.referralPromptTile }).isEmpty()
            assertThat(copy.carouselComponent!!.tiles).hasSize(brands.size)
        }
        with(TestWarningAppender.takeEntries().single()) {
            assertThat(message).isEqualTo("R2B referral tile image lookup failed")
            assertThat(throwable).isInstanceOf(IllegalStateException::class.java)
        }
    }

    @Test
    fun `an immersive carousel on the mobile app never selects referral tile images`() {
        val brands = List(8) { Token.generate<BRAND>() }
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
            brands = brands,
            immersiveBrandTilesBuilder = mockk {
                every { buildTiles(any(), any(), any()) } returns immersiveTiles(brands)
            },
        )
        val data = recommender.resolveUpdatedData(context())!!.copy(products = productsFor(brands.first()))
        val appContext = context().apply { setPlatform(LayoutElement.Platform.APP) }

        recommender.convert(appContext, data, batch(brands))

        verify(exactly = 0) { imageSelector.select(any()) }
    }

    @Test
    fun `a classic carousel carries the referral tile without a layout or small images`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served() },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        val referralTiles = components.flatMap { copy -> copy.carouselComponent!!.tiles.mapNotNull { it.referralPromptTile } }
        assertThat(referralTiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.layout).isNull()
            assertThat(tile.secondaryImages).isEmpty()
        }
    }

    @Test
    fun `control with the zero view window brands serves it still gets the assign action and withheld_control`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient {
                served().copy(viewWindow = ReferralTileViewWindow(windowViews = 0, pinGeneration = 0))
            },
        )

        val data = recommender.resolveUpdatedData(context())!!
        val components = recommender.convert(context(), data, batch())

        assertThat(carouselOnView(components)).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_CONTROL, Variant.CONTROL)
        with(peteRequests.single().parameterTokens) {
            assertThat(this[10]).isEqualTo("0")
            assertThat(this[11]).isEqualTo("0")
        }
    }

    @Test
    fun `an exposure-suppressed treatment retailer gets the assign action, no tile and withheld_suppressed`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient {
                ReferralTileServingDecision.Withheld(
                    reason = "SUPPRESSED",
                    suppressedReason = "VIEW_CAP_REACHED",
                    topRow = row(),
                    viewWindow = ReferralTileViewWindow(windowViews = 10, pinGeneration = 2),
                    eligibleForAssignment = true,
                )
            },
        )

        val data = recommender.resolveUpdatedData(context())!!
        val components = recommender.convert(context(), data, batch())

        assertThat(components.single().carouselComponent!!.tiles).hasSize(brandTokens.size)
        assertThat(carouselOnView(components)).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_SUPPRESSED, Variant.TREATMENT)
        with(peteRequests.single().parameterTokens) {
            assertThat(this[1]).isEqualTo("withheld_suppressed")
            assertThat(this[10]).isEqualTo("10")
            assertThat(this[12]).isEqualTo("VIEW_CAP_REACHED")
        }
    }

    @Test
    fun `an ineligible retailer gets an unchanged carousel, no assignment and withheld_ineligible`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient {
                ReferralTileServingDecision.Withheld(
                    reason = "ALREADY_REFERRED",
                    suppressedReason = null,
                    topRow = row(),
                    viewWindow = null,
                    eligibleForAssignment = false,
                )
            },
        )

        val data = recommender.resolveUpdatedData(context())!!

        assertThat(data.referralTile?.arm).isNull()
        assertCarouselUnchanged(recommender.convert(context(), data, batch()))
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_INELIGIBLE, Variant.UNASSIGNED)
        assertThat(peteRequests).isEmpty()
    }

    @Test
    fun `control with a serving error or a timed-out node gets no assign action and no decision event`() {
        val erroring = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { error("brands-service unavailable") },
        )
        val erroringComponents = erroring.convert(context(), erroring.resolveUpdatedData(context())!!, batch())
        val timedOut = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
        )
        val failedNode = Result.failure<BrandPageReferralTileServing>(IllegalStateException("node timed out"))
        val timedOutComponents = timedOut.convert(context(), timedOut.resolveUpdatedData(context(), failedNode)!!, batch())

        assertThat(carouselOnView(erroringComponents)).containsExactly(*baselineOnView().toTypedArray())
        assertThat(carouselOnView(timedOutComponents)).containsExactly(*baselineOnView().toTypedArray())
        assertNoDecisionRecorded()
        assertThat(peteRequests).isEmpty()
    }

    @Test
    fun `control receiving a suppressed decision is assigned as withheld_control`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient {
                ReferralTileServingDecision.Withheld(
                    reason = "SUPPRESSED",
                    suppressedReason = "VIEW_CAP_REACHED",
                    topRow = row(),
                    viewWindow = ReferralTileViewWindow(windowViews = 10, pinGeneration = 2),
                    eligibleForAssignment = true,
                )
            },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        assertThat(components.single().carouselComponent!!.tiles)
            .isEqualTo(baselineCarousel().single().carouselComponent!!.tiles)
        assertThat(carouselOnView(components)).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_CONTROL, Variant.CONTROL)
        assertThat(peteRequests.single().parameterTokens[1]).isEqualTo("withheld_control")
    }

    @Test
    fun `control with every row already referred gets no assign action`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient {
                ReferralTileServingDecision.Withheld(
                    reason = "ALREADY_REFERRED",
                    suppressedReason = null,
                    topRow = row(),
                    viewWindow = null,
                    eligibleForAssignment = false,
                )
            },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        assertCarouselUnchanged(components)
        assertThat(carouselOnView(components)).containsExactly(*baselineOnView().toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_INELIGIBLE, Variant.UNASSIGNED)
        assertThat(peteRequests).isEmpty()
    }

    @Test
    fun `a served row missing logging-only fields still renders the tile and logs them as empty`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.TREATMENT,
            client = StubReferralTileCandidateClient { served(row = loggingFreeRow()) },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        with(components.last()) {
            assertThat(carouselComponent!!.tiles[brandTokens.size].referralPromptTile!!.entityToken)
                .isEqualTo(ENTITY_TOKEN)
            assertThat(onView).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        }
        assertDecisionRecorded(ReferralTileDecision.SERVED, Variant.TREATMENT)
        with(peteRequests.single().parameterTokens) {
            assertThat(this[5]).isEmpty()
            assertThat(this[6]).isEmpty()
        }
    }

    @Test
    fun `control with a served row missing logging-only fields gets the same assign action`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served(row = loggingFreeRow()) },
        )

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, batch())

        assertThat(carouselOnView(components)).containsExactly(*(baselineOnView() + r2bAssign()).toTypedArray())
        assertDecisionRecorded(ReferralTileDecision.WITHHELD_CONTROL, Variant.CONTROL)
    }

    @Test
    fun `no recovered brand tiles means no carousel and no decision event`() {
        val recommender = recommender(
            killSwitch = true,
            arm = R2BOneClickReferralTileArm.CONTROL,
            client = StubReferralTileCandidateClient { served() },
        )
        val emptyBatch = mockk<TileBatch> {
            every { isEmpty() } returns false
            every { recoverBrandTiles(brandTokens) } returns mapOf()
        }

        val components = recommender.convert(context(), recommender.resolveUpdatedData(context())!!, emptyBatch)

        assertThat(components).isEmpty()
        assertNoDecisionRecorded()
    }

    @Test
    fun `the legacy layout path never calls serving and records nothing`() {
        val client = StubReferralTileCandidateClient { served() }
        val recommender = recommender(killSwitch = true, arm = R2BOneClickReferralTileArm.TREATMENT, client = client)
        val legacyContext = context().apply { setConvertToLegacyLayoutElementComponents(true) }

        val data = recommender.resolveUpdatedData(legacyContext)!!
        val components = recommender.convert(legacyContext, data, batch())

        assertThat(client.calls).isEqualTo(0)
        assertCarouselUnchanged(components, context = legacyContext)
        assertNoDecisionRecorded()
    }

    private fun recommender(
        killSwitch: Boolean,
        arm: R2BOneClickReferralTileArm?,
        client: ReferralTileCandidateClient,
        brands: List<Token<BRAND>> = brandTokens,
        isSlateCarousel: Boolean = false,
        immersiveBrandTilesBuilder: BrandPageImmersiveBrandTilesBuilder = mockk(),
    ): BrandPageBrandsYouMayLikeSduiRecommender {
        val gate = mockk<R2BOneClickReferralTileGate> {
            every { isEnabled(retailerToken) } returns killSwitch
            every { arm(any()) } answers { arm!! }
        }
        val recommendationService = mockk<BrandsYouMayLikeRecommendationService> {
            every { resolveRecommendation(context = any(), platformId = "web", minimumSimilarBrands = any()) } returns
                BrandsYouMayLikeRecommendationService.Recommendation(
                    onClickEventName = COMPONENT_NAME,
                    brandTokens = brands,
                )
        }
        val recommender = BrandPageBrandsYouMayLikeSduiRecommender(
            brandCarouselBuilder = if (isSlateCarousel) {
                slateBrandCarouselBuilder()
            } else {
                RecommenderBrandCarouselBuilderTestFactory.create(brandTileResolver)
            },
            immersiveBrandTilesBuilder = immersiveBrandTilesBuilder,
            genericServerDrivenLayoutConverter = genericServerDrivenLayoutConverter,
            impressionsRecorder = impressionsRecorder,
            stringTranslator = stringTranslator,
            brandPageReferralTileResolver = BrandPageReferralTileResolver(
                sduiReferralPromptTileFactory = tileFactory,
                referralTileDecisionRecorder = ReferralTileDecisionRecorder(peteEventRecorder),
                referralTileImageSelector = imageSelector,
            ),
            settings = mockk(),
        )
        upstreamNodes[recommender] = UpstreamNodes(
            recommendation = BrandPageBrandsYouMayLikeRecommendationProducer(
                brandsYouMayLikeRecommendationService = recommendationService,
                requestInformationProvider = requestInformationProvider,
            ),
            referralTile = BrandPageReferralTileProducer(
                r2bOneClickReferralTileGate = gate,
                referralTileCandidateClient = client,
                configVars = configVars,
            ),
        )
        return recommender
    }

    private fun assertDecisionRecorded(decision: ReferralTileDecision, variant: Variant) {
        assertThatMetric(ReferralTileDecisionMetric)
            .withLabels(
                DECISION withValue decision,
                VARIANT withValue variant,
                ENTRY_POINT withValue ReferralCandidate.EntryPoint.BYML_CAROUSEL,
                SOURCE_TYPE withValue ReferralTileSourceType.POS_TABLE,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun assertNoDecisionRecorded() {
        assertThatMetric(ReferralTileDecisionMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun slateBrandCarouselBuilder(): RecommenderBrandCarouselBuilder {
        val slateSession = mockk<RetailerSessionData>(relaxed = true)
        return RecommenderBrandCarouselBuilderTestFactory.create(
            tileResolver = brandTileResolver,
            settings = mockk { every { get(slateSession, SDUI_SLATE_CAROUSEL_261006) } returns true },
            sessionDataProvider = mockk<SessionDataProvider> { every { get() } returns slateSession },
        )
    }

    private fun BrandPageBrandsYouMayLikeSduiRecommender.resolveUpdatedData(
        context: LayoutCompilerContext,
        referralTile: Result<BrandPageReferralTileServing>? = null,
    ): BrandPageBrandsYouMayLikeUpdatedData? {
        val nodes = checkNotNull(upstreamNodes[this])
        return toUpdatedData(
            recommendation = nodes.recommendation.produces(context, BrandPageCarouselGate.TemplateOnly).recommendation,
            assignsExperiment = true,
            referralTile = referralTile
                ?: runCatching { nodes.referralTile.produces(context, BrandPageCarouselGate.TemplateOnly) },
            products = Result.success(BrandPageBrandsYouMayLikeProducts.NONE),
        )
    }

    private fun assertCarouselUnchanged(
        components: List<Component>,
        context: LayoutCompilerContext = context(),
    ) {
        assertThat(encode(components)).isEqualTo(encode(baselineCarousel(context)))
    }

    private fun baselineCarousel(
        context: LayoutCompilerContext = context(),
    ): List<Component> {
        val baseline = recommender(
            killSwitch = false,
            arm = null,
            client = StubReferralTileCandidateClient { error("unused") },
        )
        return baseline.convert(context, baseline.resolveUpdatedData(context)!!, batch())
    }

    private fun servedPlacement(): ReferralTilePlacement {
        val resolver = BrandPageReferralTileResolver(
            sduiReferralPromptTileFactory = tileFactory,
            referralTileDecisionRecorder = ReferralTileDecisionRecorder(peteEventRecorder),
            referralTileImageSelector = imageSelector,
        )
        val state = BrandPageReferralTileState(
            retailerSessionData = mockk(relaxed = true),
            decision = served(),
            arm = R2BOneClickReferralTileArm.TREATMENT,
        )
        return checkNotNull(resolver.insert(state, isImmersive = false).tilePlacement)
    }

    private fun immersiveTiles(brands: List<Token<BRAND>>): List<Tile> = brands.mapIndexed { index, token ->
        SDUIImmersiveBrandTileFactory.buildTile(
            brandTile = BrandTile(),
            brandToken = token.id,
            mainImage = Image(),
            brandImpressionId = "impression-${token.id}",
            insiderLabelTexts = listOf(),
            productImages = listOf(),
            productContainerDefinition = ProductContainerDefinition(),
            tilePosition = index,
            onView = listOf(),
            onClick = listOf(),
        )
    }

    private fun productsFor(brand: Token<BRAND>): BrandPageBrandsYouMayLikeProducts = BrandPageBrandsYouMayLikeProducts(
        productsByBrand = mapOf(brand to listOf(RecommendedProduct(productToken = Token.generate<PRODUCT>(), image = null))),
        hydratedProducts = mapOf(),
    )

    private fun baselineOnView(): List<Action> = listOf(
        Action(logEvent = LoggingAction(eventName = OnViewEventNames.LEGACY_LAYOUT_ELEMENT_VIEW)),
        Action(logEvent = LoggingAction(eventName = OnViewEventNames.LEGACY_BRANDS_CAROUSELS_VIEW)),
        Action(assignSetting = AssignSettingAction(settingName = LayoutServiceSetting.IMMERSIVE_BRAND_TILE_BYML_XP_261124.name)),
    )

    private fun r2bAssign(): Action =
        Action(assignSetting = AssignSettingAction(settingName = R2BSetting.R2B_BYML_ONE_CLICK_REFERRAL_TILE_XP_261007.name))

    private fun carouselOnView(components: List<Component>): List<Action> = components.single().onView

    private fun encode(components: List<Component>): List<String> =
        components.map { it.copy(id = null).encode().toList().toString() }

    private fun batch(brands: List<Token<BRAND>> = brandTokens): TileBatch = mockk {
        every { isEmpty() } returns false
        every { recoverBrandTiles(brands) } returns brands.associateWith { token ->
            EnrichedBrandTile(brandTile = BrandTile(token = token.id), layoutBrand = null, reviewSummary = null)
        }
    }

    private fun served(row: ReferralTileRowContext = row()): ReferralTileServingDecision.Served = ReferralTileServingDecision.Served(
        candidate = ReferralTileCandidate(
            displayName = "Juniper & Co",
            inputRequired = false,
            heroImage = Image(url = "https://cdn.faire.com/hero.png"),
            avatarImage = null,
            maxReward = FaireMoney(amountCents = 100_000, currency = "USD"),
            priorReferralSentAt = null,
            row = row,
        ),
        viewWindow = ReferralTileViewWindow(windowViews = 3, pinGeneration = 2),
    )

    private fun row(): ReferralTileRowContext = ReferralTileRowContext(
        entityType = ReferralCandidate.EntityType.BRAND,
        entityToken = ENTITY_TOKEN,
        etlRunAt = ETL_RUN_AT,
        sourceType = ReferralTileSourceType.POS_TABLE,
        heroImageType = ReferralCandidate.HeroImageType.BRAND_CATEGORY,
        serverRankIndex = 0,
    )

    private fun loggingFreeRow(): ReferralTileRowContext = row().copy(
        etlRunAt = null,
        serverRankIndex = null,
    )

    private fun feedContext(page: Int): LayoutCompilerContext {
        val feedCompiler = mockk<BrandPageFeedLayoutCompiler>(relaxed = true) {
            every { extraCarouselTilesPerSlideAboveMobile } returns BrandPageFeedCarouselSlotStyle.EXTRA_TILES_PER_SLIDE
            every { getPageTemplate(any()) } returns mockk {
                every { orderedRecommenderClassNames(any()) } returns
                    listOf(BrandPageBrandsYouMayLikeSduiRecommender::class.simpleName!!)
            }
        }
        return context().setLayoutCompiler(feedCompiler).setPageNumber(page)
    }

    private fun context(): UnimplementedLayoutCompilerContext {
        val session = mockk<RetailerSessionData>(relaxed = true) {
            every { retailerToken } returns this@BrandPageBrandsYouMayLikeReferralTileTest.retailerToken
            every { userToken } returns Token.generate<USER>()
        }
        val token = retailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = token
        }.apply { setRequestId("test-request") }
    }
}
