package com.faire.fulfillment.jobs

import com.faire.api.isIllegalStateException
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentPollInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentIngestor
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundStaleShipmentFinder
import com.faire.shipping.fulfillment.service.shipbob.InboundShipmentPollFilters
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver.Companion.INBOUND_SHIPMENT_SYNC_CONFIG_TYPES
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val FIRST_EXTERNAL_ID = "inbound_1"
private const val SECOND_EXTERNAL_ID = "inbound_2"
private const val STALE_EXTERNAL_ID = "inbound_stale"
private const val OMITTED_EXTERNAL_ID = "inbound_omitted"
private const val MISSING_FULFILLMENT_CENTER_MESSAGE =
    "No Faire fulfillment center for SHIPBOB warehouse fc_1 on inbound shipment inbound_1"

private data class RecordedVendorStatusCall(
    val brandToken: Token<BRAND>,
    val page: Int,
    val vendorStatuses: List<String>?,
)

private data class RecordedExternalIdsCall(
    val brandToken: Token<BRAND>,
    val page: Int,
    val externalIds: List<String>,
    val vendorStatuses: List<String>?,
)

private data class RecordedStaleFinderCall(
    val brandToken: Token<BRAND>,
    val idsAlreadyRefreshed: Set<String>,
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentPollInboundShipmentsJobHandlerUnitTest {
    private val fulfillmentInboundShipmentPageLister = mockk<FulfillmentInboundShipmentPageLister>()
    private val fulfillmentInboundShipmentIngestor = mockk<FulfillmentInboundShipmentIngestor>()
    private val staleInboundShipmentFinder = mockk<FulfillmentInboundStaleShipmentFinder>()
    private val shipbobSyncSettingsResolver = mockk<ShipbobSyncSettingsResolver>()
    private val handler = FulfillmentPollInboundShipmentsJobHandler(
        fulfillmentInboundShipmentPageLister = fulfillmentInboundShipmentPageLister,
        fulfillmentInboundShipmentIngestor = fulfillmentInboundShipmentIngestor,
        staleInboundShipmentFinder = staleInboundShipmentFinder,
        shipbobSyncSettingsResolver = shipbobSyncSettingsResolver,
        randoms = TestRandoms.create(RealRandoms()),
    )
    private val brandToken = Token.generate<BRAND>()
    private val vendorStatusCalls = mutableListOf<RecordedVendorStatusCall>()
    private val externalIdsCalls = mutableListOf<RecordedExternalIdsCall>()
    private val ingestedInboundShipments = mutableListOf<List<FulfillmentInboundShipmentResponse>>()
    private val nonTerminalPages = mutableMapOf<Int, List<FulfillmentInboundShipmentResponse>>()
    private val staleShipmentsByExternalId = mutableMapOf<String, FulfillmentInboundShipmentResponse>()
    private val staleFinderCalls = mutableListOf<RecordedStaleFinderCall>()
    private var hasValidAuth = true
    private var inboundShipmentSyncEnabled = true
    private var reportedTotalPages: Int? = null
    private var reportedTotalCount: Int? = null
    private var stalePageSize = PAGE_SIZE_DEFAULT
    private var reportStaleTotalCount = false
    private var staleIdsToReturn: List<String> = listOf()

    @BeforeEach
    fun setUp() {
        every {
            shipbobSyncSettingsResolver.isSyncEnabled(any(), INBOUND_SHIPMENT_SYNC_CONFIG_TYPES)
        } answers { inboundShipmentSyncEnabled }
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any(), any(), any())
        } answers {
            val externalIds = arg<List<String>?>(3)
            val page = secondArg<Int>()
            if (externalIds != null) {
                externalIdsCalls += RecordedExternalIdsCall(
                    brandToken = firstArg(),
                    page = page,
                    externalIds = externalIds,
                    vendorStatuses = thirdArg(),
                )
                val staleShipments = externalIds.mapNotNull { staleShipmentsByExternalId[it] }
                FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipmentListPage(
                    inboundShipments = staleShipments.drop((page - 1) * stalePageSize).take(stalePageSize),
                    page = page,
                    pageSize = stalePageSize,
                    totalCount = staleShipments.size.takeIf { reportStaleTotalCount },
                )
            } else {
                vendorStatusCalls += RecordedVendorStatusCall(
                    brandToken = firstArg(),
                    page = page,
                    vendorStatuses = thirdArg(),
                )
                if (!hasValidAuth) {
                    null
                } else {
                    FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipmentListPage(
                        inboundShipments = nonTerminalPages[page] ?: listOf(),
                        page = page,
                        totalPages = reportedTotalPages,
                        totalCount = reportedTotalCount,
                    )
                }
            }
        }
        every {
            staleInboundShipmentFinder.findPossiblyFinishedIds(any(), any())
        } answers {
            staleFinderCalls += RecordedStaleFinderCall(brandToken = firstArg(), idsAlreadyRefreshed = secondArg())
            staleIdsToReturn
        }
        every {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(any(), any(), any())
        } answers {
            ingestedInboundShipments += thirdArg<List<FulfillmentInboundShipmentResponse>>()
        }
    }

    @Test
    fun `returns skip without calling the vendor when inbound shipment sync is disabled`() {
        inboundShipmentSyncEnabled = false
        nonTerminalPages[1] = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))

        val result = handler.handle(job())

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("INBOUND_SHIPMENT_SYNC not enabled for brand ${brandToken.id}")
        }
        assertThat(vendorStatusCalls).isEmpty()
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `returns skip when there is no valid auth`() {
        hasValidAuth = false

        val result = handler.handle(job())

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("no valid auth for brand ${brandToken.id}")
        }
        assertThat(ingestedInboundShipments).isEmpty()
        assertThat(staleFinderCalls).isEmpty()
        assertThat(externalIdsCalls).isEmpty()
    }

    @Test
    fun `skips without ingesting when auth is revoked between pages`() {
        nonTerminalPages[1] = fullPageShipments()
        reportedTotalPages = 2
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), 2, any())
        } returns null

        val result = handler.handle(job())

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("no valid auth for brand ${brandToken.id}")
        }
        assertThat(ingestedInboundShipments).isEmpty()
        assertThat(staleFinderCalls).isEmpty()
    }

    @Test
    fun `does nothing when the non-terminal list is empty and nothing is stale`() {
        val result = handler.handle(job())

        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(retry).isFalse()
        }
        assertThat(vendorStatusCalls).containsExactly(expectedVendorStatusCall(1))
        assertThat(ingestedInboundShipments).isEmpty()
        assertThat(staleFinderCalls).containsExactly(
            RecordedStaleFinderCall(brandToken = brandToken, idsAlreadyRefreshed = setOf()),
        )
    }

    @Test
    fun `ingests a short non-terminal page`() {
        val listed = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID),
            FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = SECOND_EXTERNAL_ID),
        )
        nonTerminalPages[1] = listed

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(vendorStatusCalls).containsExactly(expectedVendorStatusCall(1))
        assertThat(ingestedInboundShipments.single()).isEqualTo(listed)
    }

    @Test
    fun `pages the non-terminal list using the vendor reported total pages`() {
        val firstPage = fullPageShipments()
        val secondPage = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        nonTerminalPages[1] = firstPage
        nonTerminalPages[2] = secondPage
        reportedTotalPages = 2

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(vendorStatusCalls).containsExactly(
            expectedVendorStatusCall(1),
            expectedVendorStatusCall(2),
        )
        assertThat(ingestedInboundShipments.single()).isEqualTo(firstPage + secondPage)
    }

    @Test
    fun `pages the non-terminal list using the vendor reported total count`() {
        nonTerminalPages[1] = fullPageShipments()
        nonTerminalPages[2] = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        reportedTotalCount = PAGE_SIZE_DEFAULT + 1

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(vendorStatusCalls).containsExactly(
            expectedVendorStatusCall(1),
            expectedVendorStatusCall(2),
        )
    }

    @Test
    fun `fails the tick when the vendor omits the page count on a full first page`() {
        nonTerminalPages[1] = fullPageShipments()

        assertThatThrownBy { handler.handle(job()) }
            .isIllegalStateException(
                "ShipBob returned neither Total-Pages nor Total-Count for brand ${brandToken.id} on a full " +
                    "first page, so the remaining pages are unknown",
            )

        assertThat(ingestedInboundShipments).isEmpty()
        assertThat(staleFinderCalls).isEmpty()
    }

    @Test
    fun `treats a short first page without a page count as the only page`() {
        val listed = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        nonTerminalPages[1] = listed

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(vendorStatusCalls).containsExactly(expectedVendorStatusCall(1))
        assertThat(ingestedInboundShipments.single()).isEqualTo(listed)
    }

    @Test
    fun `defers retry when the non-terminal list is RateLimited`() {
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any(), any(), any())
        } throws rateLimited

        val result = handler.handle(job())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(ingestedInboundShipments).isEmpty()
        assertThat(staleFinderCalls).isEmpty()
    }

    @Test
    fun `defers retry when fetchContainersAndCreateOrUpdate is RateLimited`() {
        nonTerminalPages[1] = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(any(), any(), any())
        } throws rateLimited

        val result = handler.handle(job())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(staleFinderCalls).isEmpty()
    }

    @Test
    fun `does not catch a fulfillment center miss from createOrUpdate`() {
        nonTerminalPages[1] = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        every {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(any(), any(), any())
        } throws IllegalStateException(MISSING_FULFILLMENT_CENTER_MESSAGE)

        assertThatThrownBy { handler.handle(job()) }
            .isIllegalStateException(MISSING_FULFILLMENT_CENTER_MESSAGE)

        assertThat(staleFinderCalls).isEmpty()
    }

    @Test
    fun `lists stale external ids and ingests the returned shipments`() {
        val stale = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = STALE_EXTERNAL_ID)
        staleShipmentsByExternalId[STALE_EXTERNAL_ID] = stale
        staleIdsToReturn = listOf(STALE_EXTERNAL_ID)

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(externalIdsCalls).containsExactly(
            RecordedExternalIdsCall(brandToken = brandToken, page = 1, externalIds = listOf(STALE_EXTERNAL_ID), vendorStatuses = null),
        )
        assertThat(ingestedInboundShipments.single()).isEqualTo(listOf(stale))
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `ingests all stale pages when the vendor returns a smaller page size`(reportsTotalCount: Boolean) {
        val returnedShipments = seedStaleShipmentsAcrossTwoPages()
        reportStaleTotalCount = reportsTotalCount

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(externalIdsCalls).containsExactly(
            RecordedExternalIdsCall(brandToken = brandToken, page = 1, externalIds = staleIdsToReturn, vendorStatuses = null),
            RecordedExternalIdsCall(brandToken = brandToken, page = 2, externalIds = staleIdsToReturn, vendorStatuses = null),
        )
        assertThat(ingestedInboundShipments).containsExactly(returnedShipments)
    }

    @Test
    fun `does not fail the tick when a stale id is omitted from the vendor list`() {
        val returnedStale = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = STALE_EXTERNAL_ID)
        staleShipmentsByExternalId[STALE_EXTERNAL_ID] = returnedStale
        staleIdsToReturn = listOf(STALE_EXTERNAL_ID, OMITTED_EXTERNAL_ID)

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(externalIdsCalls.single().externalIds)
            .containsExactly(STALE_EXTERNAL_ID, OMITTED_EXTERNAL_ID)
        assertThat(ingestedInboundShipments.single()).isEqualTo(listOf(returnedStale))
    }

    @Test
    fun `passes the non-terminal list ids to the stale finder`() {
        nonTerminalPages[1] = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))

        handler.handle(job())

        assertThat(staleFinderCalls).containsExactly(
            RecordedStaleFinderCall(brandToken = brandToken, idsAlreadyRefreshed = setOf(FIRST_EXTERNAL_ID)),
        )
    }

    @Test
    fun `skips when auth is revoked before the stale list`() {
        val nonTerminal = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = FIRST_EXTERNAL_ID))
        nonTerminalPages[1] = nonTerminal
        staleIdsToReturn = listOf(STALE_EXTERNAL_ID)
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any(), any(), isNull(inverse = true))
        } returns null

        val result = handler.handle(job())

        with(result) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("no valid auth for brand ${brandToken.id}")
        }
        assertThat(ingestedInboundShipments).containsExactly(nonTerminal)
    }

    @Test
    fun `defers retry when the stale list is RateLimited`() {
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        staleIdsToReturn = listOf(STALE_EXTERNAL_ID)
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any(), any(), isNull(inverse = true))
        } throws rateLimited

        val result = handler.handle(job())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(vendorStatusCalls).containsExactly(expectedVendorStatusCall(1))
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `defers retry without ingesting a partial stale chunk when the second page is RateLimited`() {
        seedStaleShipmentsAcrossTwoPages()
        reportStaleTotalCount = true
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(brandToken, 2, null, staleIdsToReturn)
        } throws rateLimited

        val result = handler.handle(job())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(ingestedInboundShipments).isEmpty()
    }

    @Test
    fun `ingests each chunk of stale ids that exceed a vendor page`() {
        val staleIds = moreThanOnePageOfStaleIds()

        val result = handler.handle(job())

        assertThat(result.succeeded).isTrue()
        assertThat(externalIdsCalls.map { it.externalIds }).containsExactly(
            staleIds.take(PAGE_SIZE_DEFAULT),
            staleIds.takeLast(1),
        )
        assertThat(ingestedInboundShipments.map { shipments -> shipments.map { it.vendorId } }).containsExactly(
            staleIds.take(PAGE_SIZE_DEFAULT),
            staleIds.takeLast(1),
        )
    }

    @Test
    fun `keeps earlier stale chunks ingested when a later chunk is RateLimited`() {
        val staleIds = moreThanOnePageOfStaleIds()
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentInboundShipmentPageLister.listPageOrNull(any(), any(), any(), staleIds.takeLast(1))
        } throws rateLimited

        val result = handler.handle(job())

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(ingestedInboundShipments.map { shipments -> shipments.map { it.vendorId } }).containsExactly(
            staleIds.take(PAGE_SIZE_DEFAULT),
        )
    }

    private fun seedStaleShipmentsAcrossTwoPages(): List<FulfillmentInboundShipmentResponse> {
        val returnedIds = listOf(FIRST_EXTERNAL_ID, SECOND_EXTERNAL_ID, STALE_EXTERNAL_ID)
        val returnedShipments = returnedIds.map { FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = it) }
        staleShipmentsByExternalId.putAll(returnedShipments.associateBy { it.vendorId })
        staleIdsToReturn = returnedIds + OMITTED_EXTERNAL_ID
        stalePageSize = 2
        return returnedShipments
    }

    private fun moreThanOnePageOfStaleIds(): List<String> {
        val staleIds = (0 until PAGE_SIZE_DEFAULT + 1).map { "stale_$it" }
        for (staleId in staleIds) {
            staleShipmentsByExternalId[staleId] =
                FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = staleId)
        }
        staleIdsToReturn = staleIds
        return staleIds
    }

    private fun expectedVendorStatusCall(page: Int): RecordedVendorStatusCall = RecordedVendorStatusCall(
        brandToken = brandToken,
        page = page,
        vendorStatuses = InboundShipmentPollFilters.NON_TERMINAL_VENDOR_STATUSES,
    )

    private fun job(): FulfillmentPollInboundShipmentsJob =
        FulfillmentPollInboundShipmentsJob(brandToken = brandToken)

    private fun fullPageShipments(): List<FulfillmentInboundShipmentResponse> =
        List(PAGE_SIZE_DEFAULT) { FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(vendorId = "open_$it") }
}
