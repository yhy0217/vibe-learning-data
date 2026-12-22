package com.faire.layout.actions.insights

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.toToken
import com.faire.core.event.Event
import com.faire.core.event.EventBusPublishException
import com.faire.core.event.EventPublisher
import com.faire.core.event.StreamName
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.events.NoopImpressionsRecorder
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverterTestFactory
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.proto.data.LeanProductTile
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.BRAND_UPDATES_BRANDS
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.ProductSurfaceContainer.BRAND_UPDATES_PRODUCTS
import com.faire.proto.logging.ProductSurfaceContainer.MY_BRANDS_PRODUCTS
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandUpdatesRequest
import com.faire.proto.retailer.RetailerBrandUpdatesResponse
import com.faire.proto.retailer.RetailerInsightViewsRequest
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.retailers.MarkRetailerInsightsSeenRequestEvent
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutV3InsightsActionUnitTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerBrandInsightsFetcher = mockk<RetailerBrandInsightsFetcher>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true)
    private val eventPublisher = FakeEventPublisher()
    private val clock = mockk<Clock>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver> {
        every { getRenderableTileAdaptorOrNull(any(), any()) } returns null
    }
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private lateinit var action: LayoutV3InsightsAction

    private val retailerToken = "r_test_retailer".toToken<RETAILER>()
    private val now = DateTime.parse("2026-07-15T00:00:00Z")

    @BeforeEach
    fun setUp() {
        action = LayoutV3InsightsAction(
            sessionDataProvider = sessionDataProvider,
            retailerBrandInsightsFetcher = retailerBrandInsightsFetcher,
            impressionsRecorder = impressionsRecorder,
            eventPublisher = eventPublisher,
            clock = clock,
            legacyProductTileConverter = LegacyProductTileConverterTestFactory.create(
                adaptorResolver = renderableTileAdaptorResolver,
                requestInformationProvider = requestInformationProvider,
            ),
        )
        every { clock.currentDateTime() } returns now
    }

    @Test
    fun `getBrandUpdates returns insights with generated impression ids`() {
        val sessionData = mockk<SessionData>()
        val request = RetailerBrandUpdatesRequest(pageSize = 5)
        val insight = RetailerBrandUpdatesResponse.BrandUpdateInformation(
            brandToken = "b_test_brand",
            productTiles = listOf(),
        )
        val recordedImpressionRequest = mockk<ImpressionsRecorder.RecordedImpressionRequest>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.retailerToken } returns retailerToken
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = request.nextPageCursor,
                retailerToken = retailerToken,
                requestId = any(),
                pageSize = 5,
                insightTypes = null,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            )
        } returns Pair(listOf(insight), "next-cursor")
        every {
            impressionsRecorder.storeImpressionRequest(
                request = null,
                path = "/api/insights/updates",
                requestId = any(),
                componentContainerData = any(),
            )
        } returns recordedImpressionRequest
        every { impressionsRecorder.generateImpressionId() } returns "generated-impression-id"

        val response = action.getBrandUpdates(request, BrandUpdatesSortBy.RELEVANCY)

        assertThat(response.nextPageCursor).isEqualTo("next-cursor")
        assertThat(response.brandUpdateInformationList).hasSize(1)
        assertThat(response.brandUpdateInformationList.first().impressionId).isEqualTo("generated-impression-id")
    }

    @Test
    fun `getBrandUpdates records BRAND_UPDATES_PRODUCTS even when the client sends a different container`() {
        val recordingImpressionsRecorder = RecordingImpressionsRecorder()
        action = LayoutV3InsightsAction(
            sessionDataProvider = sessionDataProvider,
            retailerBrandInsightsFetcher = retailerBrandInsightsFetcher,
            impressionsRecorder = recordingImpressionsRecorder,
            eventPublisher = eventPublisher,
            clock = clock,
            legacyProductTileConverter = LegacyProductTileConverterTestFactory.create(
                adaptorResolver = renderableTileAdaptorResolver,
                requestInformationProvider = requestInformationProvider,
            ),
        )
        val sessionData = mockk<SessionData>()
        val request = RetailerBrandUpdatesRequest(
            pageSize = 5,
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = MY_BRANDS_PRODUCTS,
            ),
        )
        val insight = RetailerBrandUpdatesResponse.BrandUpdateInformation(
            brandToken = "b_test_brand",
            productTiles = listOf(),
        )
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.retailerToken } returns retailerToken
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = request.nextPageCursor,
                retailerToken = retailerToken,
                requestId = any(),
                pageSize = 5,
                insightTypes = null,
                sortBy = BrandUpdatesSortBy.RELEVANCY,
                isFirstPageLoad = true,
            )
        } returns Pair(listOf(insight), "next-cursor")

        every { renderableTileAdaptorResolver.getRenderableTileAdaptorOrNull(any(), any()) } answers {
            assertThat(recordingImpressionsRecorder.productSurfaceContainer).isEqualTo(BRAND_UPDATES_PRODUCTS)
            null
        }

        action.getBrandUpdates(request, BrandUpdatesSortBy.RELEVANCY)

        with(recordingImpressionsRecorder) {
            assertThat(componentContainerData).containsExactly(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = BRAND_UPDATES_PRODUCTS,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
                ComponentContainerData.forBrand(
                    brandSurfaceContainer = BRAND_UPDATES_BRANDS,
                    brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
                ),
            )
            assertThat(productSurfaceContainer).isEqualTo(BRAND_UPDATES_PRODUCTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `renderable conversion preserves insight boundaries including empty insights`() {
        val insights = stubInsightsForConversion()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptorResolver.getRenderableTileAdaptorOrNull(any(), any()) } returns adaptor
        every { adaptor.adapt(any(), any()) } answers {
            val tile = firstArg<ProductTileData>()
            RenderableProductTile(metadata = RenderableProductTileMetadata(productToken = tile.product!!.token))
        }

        val response = action.getBrandUpdates(RetailerBrandUpdatesRequest(), null)

        val productTokensByInsight = response.brandUpdateInformationList.map { insight ->
            insight.renderableProductTiles.map { it.metadata!!.productToken }
        }
        assertThat(productTokensByInsight)
            .containsExactlyElementsOf(insights.map { it.productTiles.map { tile -> tile.product!!.token } })
        assertThat(response.brandUpdateInformationList).allSatisfy { assertThat(it.productTiles).isEmpty() }
    }

    @Test
    fun `failed conversion in a later insight restores legacy tiles for every insight`() {
        val insights = stubInsightsForConversion()
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptorResolver.getRenderableTileAdaptorOrNull(any(), any()) } returns adaptor
        every { adaptor.adapt(any(), any()) } returns RenderableProductTile() andThen null

        val response = action.getBrandUpdates(RetailerBrandUpdatesRequest(), null)

        assertThat(response.brandUpdateInformationList.map { it.productTiles })
            .containsExactlyElementsOf(insights.map { it.productTiles })
        assertThat(response.brandUpdateInformationList).allSatisfy { assertThat(it.renderableProductTiles).isEmpty() }
    }

    @Test
    fun `markInsightsAsSeen publishes MarkRetailerInsightsSeenRequestEvent with the request's insight tokens`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonatingOrDelegating } returns false
        every { sessionData.retailerToken } returns retailerToken

        action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf("i_1", "i_2")))

        assertThat(eventPublisher.publishedEvents).containsExactly(
            MarkRetailerInsightsSeenRequestEvent(
                retailerToken = retailerToken,
                insightTokens = listOf("i_1".toToken<RETAILER_BRAND_INSIGHT>(), "i_2".toToken<RETAILER_BRAND_INSIGHT>()),
                requestedAt = now,
            ),
        )
    }

    @Test
    fun `markInsightsAsSeen does not publish when the session is employee impersonation`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonatingOrDelegating } returns true

        action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf("i_1")))

        assertThat(eventPublisher.publishedEvents).isEmpty()
    }

    @Test
    fun `markInsightsAsSeen does not publish when the session is a delegated service account session`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonatingOrDelegating } returns true

        action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf("i_1")))

        assertThat(eventPublisher.publishedEvents).isEmpty()
    }

    @Test
    fun `markInsightsAsSeen does not publish when insightTokens is empty`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonatingOrDelegating } returns false
        every { sessionData.retailerToken } returns retailerToken

        action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf()))

        assertThat(eventPublisher.publishedEvents).isEmpty()
    }

    @Test
    fun `markInsightsAsSeen throws bad request when session data is missing`() {
        every { sessionDataProvider.get() } returns null

        assertThatThrownBy {
            action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf("i_1")))
        }.isBadRequest()
    }

    @Test
    fun `markInsightsAsSeen propagates the exception when event publishing fails`() {
        val sessionData = mockk<SessionData>()
        every { sessionDataProvider.get() } returns sessionData
        every { sessionData.isImpersonatingOrDelegating } returns false
        every { sessionData.retailerToken } returns retailerToken
        val publishException = EventBusPublishException(
            streamName = StreamName("mark-retailer-insights-seen-requests"),
            cause = RuntimeException("boom"),
        )
        eventPublisher.exceptionToThrow = publishException

        assertThatThrownBy {
            action.markInsightsAsSeen(RetailerInsightViewsRequest(insightTokens = listOf("i_1")))
        }.isSameAs(publishException)
    }

    private fun stubInsightsForConversion(): List<RetailerBrandUpdatesResponse.BrandUpdateInformation> {
        every { requestInformationProvider.getIfInScope() } returns null
        val session = mockk<RetailerSessionData>()
        every { session.retailerToken } returns retailerToken
        every { sessionDataProvider.get() } returns session
        val insights = listOf(
            RetailerBrandUpdatesResponse.BrandUpdateInformation(
                productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = Token.generate<PRODUCT>().id))),
            ),
            RetailerBrandUpdatesResponse.BrandUpdateInformation(),
            RetailerBrandUpdatesResponse.BrandUpdateInformation(
                productTiles = listOf(LeanProductTile(product = LeanProductTile.LeanProduct(token = Token.generate<PRODUCT>().id))),
            ),
        )
        every {
            retailerBrandInsightsFetcher.getInsightsByCursor(
                cursor = any(),
                retailerToken = retailerToken,
                requestId = any(),
                pageSize = any(),
                insightTypes = any(),
                sortBy = any(),
                isFirstPageLoad = any(),
            )
        } returns Pair(insights, null)
        return insights
    }

    private class FakeEventPublisher : EventPublisher {
        val publishedEvents = mutableListOf<Event>()
        var exceptionToThrow: Exception? = null

        override fun <E : Event> publish(event: E) {
            val exception = exceptionToThrow
            if (exception != null) throw exception
            publishedEvents.add(event)
        }

        override fun <E : Event> publishAsync(event: E): Unit = throw NotImplementedError()
        override fun <E : Event> publishBatch(events: List<E>, publishedAt: DateTime): Unit = throw NotImplementedError()
        override fun <E : Event> publishBatchAsync(events: List<E>, publishedAt: DateTime): Unit = throw NotImplementedError()
    }

    private class RecordingImpressionsRecorder : ImpressionsRecorder by NoopImpressionsRecorder {
        var componentContainerData: List<ComponentContainerData> = listOf()
        var productSurfaceContainer: ProductSurfaceContainer? = null
        var productContainerVariant: ProductContainerVariant? = null

        override fun storeImpressionRequest(
            request: Message<*, *>?,
            path: String,
            requestId: String,
            cachedRequestId: String?,
            resultSetId: String?,
            componentContainerData: List<ComponentContainerData>,
            rootDataFetchId: String?,
            serviceDataFetchId: String?,
        ): ImpressionsRecorder.RecordedImpressionRequest {
            this.componentContainerData = componentContainerData
            return ImpressionsRecorder.RecordedImpressionRequest(
                path = path,
                requestId = requestId,
                cachedRequestId = cachedRequestId,
            )
        }

        override fun recordProductTiles(
            recordedImpressionRequest: ImpressionsRecorder.RecordedImpressionRequest?,
            containerName: String?,
            tiles: List<LeanProductTile>,
            brandsByToken: Map<String, LeanProductTile.Brand>,
            overridePositionsByImpressionId: Map<String, Int>,
            productSurfaceContainer: ProductSurfaceContainer?,
            productContainerVariant: ProductContainerVariant?,
            originatingDataFetchIdByImpressionId: Map<String, String>,
            originatingDataFetchV2IdByImpressionId: Map<String, String>,
            postSlottingCandidateSetIdByImpressionId: Map<String, String>,
        ) {
            this.productSurfaceContainer = productSurfaceContainer
            this.productContainerVariant = productContainerVariant
        }

        override fun generateImpressionId(forAdImpression: Boolean): String = "generated-impression-id"
    }
}
