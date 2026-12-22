package com.faire.shipping.client.fake

import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapNotNullToSet
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.settings.Settings
import com.faire.shipments.FetchShipmentDataEvent
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.client.TestShippingTrackingFixtures
import com.faire.shipping.client.createShipmentTracker
import com.faire.shipping.client.getShipmentTrackerEvents
import com.faire.shipping.client.shipmentTrackerByTrackingCodeOrNull
import com.faire.shipping.client.shipmentTrackerByVendorTrackerIdOrNull
import com.faire.shipping.client.shipmentTrackerForShipmentOrNull
import com.faire.shipping.client.singleShipmentOrNull
import com.faire.shipping.client.updateShipmentTracker
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerRequest
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerResponse
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcResponse
import com.faire.shipping.proto.GetShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetShipmentTrackerRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetOrCreateTrackerBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisTestingTrackingCodesBlockingServer
import com.faire.shipping.proto.TestingTrackingCodesRpcRequest
import com.faire.shipping.proto.TestingTrackingCodesRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val BACKDATED_SCAN_HISTORY_DAYS = 10
private const val BOUGHT_SHIPMENT_DELIVERY_DAYS = 7

private val BOUGHT_DELIVERY_PROGRESSION = listOf(
    TrackingStatus.IN_TRANSIT,
    TrackingStatus.OUT_FOR_DELIVERY,
    TrackingStatus.DELIVERED,
)

/**
 * Fake tracker RPCs backed by [ServiceEventFixture] tracker events. Simulates vendor tracking data
 * only: shipment-state advancement is owned by the monolith's refresh fake
 * (`TestRefreshShipmentFromTrackingEventConsumer`), which polls [GetOrCreateTracker] through the
 * regular async refresh flow and advances the shipment from the returned tracker.
 */
@Singleton
class FakeShippingRPCServiceApisShipmentTrackerBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val settings: Settings,
    private val anchors: FakeShipmentTrackerAnchors,
    private val eventBus: TestEventBus,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisGetTrackerByTrackingIdBlockingServer,
    ShippingRPCServiceApisGetOrCreateTrackerBlockingServer,
    ShippingRPCServiceApisTestingTrackingCodesBlockingServer,
    ShippingRPCServiceApisCreateOrUpdateDbShipmentTrackerBlockingServer,
    ResettableFake {
    private var nextGetShipmentTrackerRpcResponse: GetShipmentTrackerRpcResponse? = null
    private var nextGetOrCreateShipmentTrackerRpcResponse: GetOrCreateShipmentTrackerRpcResponse? = null
    private var nextTestingTrackingCodesRpcResponse: TestingTrackingCodesRpcResponse? = null

    // Minimum status the next polls must report per shipment, for shipments the fixture has no
    // ShipmentEvent for (written straight to the database) — there is no tracker event to advance,
    // so the floor is applied when a poll materializes their tracker.
    private val statusFloors = mutableMapOf<Token<SHIPMENT>, TrackingStatus>()

    // Once a test sets a tracker's status explicitly it owns that tracker's progression: polls stop
    // auto-advancing it (code lifecycle, bought-shipment delivery) and report the test-set state.
    private val manuallyControlled = mutableSetOf<Token<SHIPMENT>>()

    override fun reset() {
        nextGetShipmentTrackerRpcResponse = null
        nextGetOrCreateShipmentTrackerRpcResponse = null
        nextTestingTrackingCodesRpcResponse = null
        statusFloors.clear()
        manuallyControlled.clear()
    }

    override fun GetTrackerByTrackingId(request: GetShipmentTrackerRpcRequest): GetShipmentTrackerRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::GetTrackerByTrackingId, request)
        val response = nextGetShipmentTrackerRpcResponse
        if (response != null) {
            nextGetShipmentTrackerRpcResponse = null
            return response
        }

        val now = serviceEventFixture.clock.currentDateTime()
        return GetShipmentTrackerRpcResponse(
            tracker = request.vendorTrackerId
                ?.let { serviceEventFixture.shipmentTrackerByVendorTrackerIdOrNull(it) }
                ?.toShipmentTracker(now),
        )
    }

    override fun GetOrCreateTracker(
        request: GetOrCreateShipmentTrackerRpcRequest,
    ): GetOrCreateShipmentTrackerRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::GetOrCreateTracker, request)
        val response = nextGetOrCreateShipmentTrackerRpcResponse
        if (response != null) {
            nextGetOrCreateShipmentTrackerRpcResponse = null
            return response
        }

        return GetOrCreateShipmentTrackerRpcResponse(
            tracker = getOrCreateTracker(request),
        )
    }

    override fun TestingTrackingCodes(request: TestingTrackingCodesRpcRequest): TestingTrackingCodesRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::TestingTrackingCodes, request)
        val response = nextTestingTrackingCodesRpcResponse
        if (response != null) {
            nextTestingTrackingCodesRpcResponse = null
            return response
        }

        return TestingTrackingCodesRpcResponse(
            testTrackingCodes = TestShippingTrackingFixtures.testTrackingCodes(request.trackingCodes),
        )
    }

    override fun CreateOrUpdateDbShipmentTracker(
        request: CreateOrUpdateDbShipmentTrackerRequest,
    ): CreateOrUpdateDbShipmentTrackerResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::CreateOrUpdateDbShipmentTracker,
            request,
        )
        require(request.shipmentToken != null && request.shipmentTracker != null && request.nowMillis != null) {
            throw IllegalArgumentException("Missing required fields in request")
        }

        val shipmentToken = request.shipmentToken!!.toToken<SHIPMENT>()
        val tracker = request.shipmentTracker!!
        val status = tracker.status ?: TrackingStatus.UNKNOWN
        val carrier = tracker.carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN
        val vendor = tracker.vendor ?: ShipmentTrackingVendor.SHIPMENT_TRACKING_VENDOR_UNKNOWN
        val trackedStatuses = tracker.trackingDetails.mapNotNullToSet { it.status }
        val now = serviceEventFixture.clock.currentDateTime()

        val existing = serviceEventFixture.getShipmentTrackerEvents()
            .filter {
                it.token == shipmentToken &&
                    trackingCodesMatch(it.trackingCode, tracker.trackingCode) &&
                    (it.carrier == null || it.carrier == carrier)
            }
            .maxByOrNull { it.version }

        val event = if (existing != null) {
            val trackerToken = checkNotNull(existing.shipmentTrackerToken) {
                "ShipmentTrackerEvent.shipmentTrackerToken is required to update a tracker"
            }
            val statusChanged = existing.trackingStatus != status
            serviceEventFixture.updateShipmentTracker(trackerToken) { current ->
                current.copy(
                    trackingStatus = status,
                    trackingUrl = tracker.trackingUrl,
                    trackingCode = tracker.trackingCode,
                    carrier = carrier,
                    vendor = vendor,
                    trackedStatuses = trackedStatuses,
                    lastTrackingUpdate = if (statusChanged) now else current.lastTrackingUpdate,
                    vendorTrackerId = tracker.vendorTrackerId,
                )
            }
        } else {
            serviceEventFixture.createShipmentTracker(
                shipmentToken = shipmentToken,
                trackingStatus = status,
                trackingUrl = tracker.trackingUrl,
                trackingCode = tracker.trackingCode,
                carrier = carrier,
                vendor = vendor,
                trackedStatuses = trackedStatuses,
                lastTrackingUpdate = now,
                vendorTrackerId = tracker.vendorTrackerId,
            )
        }

        return CreateOrUpdateDbShipmentTrackerResponse(
            shipmentTracker = ShipmentTracker(
                trackingCode = event.trackingCode,
                carrier = event.carrier,
                vendor = event.vendor,
                vendorTrackerId = event.vendorTrackerId,
                vendorShipmentId = tracker.vendorShipmentId,
                status = event.trackingStatus,
                trackingUrl = event.trackingUrl,
            ),
        )
    }

    fun setNextGetTrackerByTrackingIdResponse(response: GetShipmentTrackerRpcResponse) {
        nextGetShipmentTrackerRpcResponse = response
    }

    fun setNextGetOrCreateTrackerResponse(response: GetOrCreateShipmentTrackerRpcResponse) {
        nextGetOrCreateShipmentTrackerRpcResponse = response
    }

    fun setNextTestingTrackingCodesResponse(response: TestingTrackingCodesRpcResponse) {
        nextTestingTrackingCodesRpcResponse = response
    }

    /**
     * Simulate new vendor tracker data: the next tracker fetch for [shipmentToken] reports [status].
     * Only moves the tracker forward; the shipment itself is untouched until the refresh flow polls.
     */
    fun setTrackerStatus(
        shipmentToken: Token<SHIPMENT>,
        status: TrackingStatus,
        estimatedDeliveryDate: DateTime? = null,
    ) {
        val now = serviceEventFixture.clock.currentDateTime()
        manuallyControlled += shipmentToken
        if (estimatedDeliveryDate != null) {
            anchors.setDeliveryEta(shipmentToken, estimatedDeliveryDate)
        }
        val existing = serviceEventFixture.shipmentTrackerForShipmentOrNull(shipmentToken)
        if (existing == null) {
            if (serviceEventFixture.singleShipmentOrNull(shipmentToken) == null) {
                // Not all shipment creates go through the fixture; a DB-only shipment has no
                // tracker event to advance, so record the floor for whichever poll first
                // materializes its tracker.
                val floor = statusFloors[shipmentToken]
                if (floor == null || rank(floor) < rank(status)) {
                    statusFloors[shipmentToken] = status
                }
                return
            }
            createTrackerCappedAt(shipmentToken, status, now)
            return
        }
        val observed = existing.orderedObservedStatuses()
        if (rank(status) <= rank(observed.last())) return
        val trackerToken = existing.shipmentTrackerToken ?: return
        serviceEventFixture.updateShipmentTracker(trackerToken) { event ->
            event.copy(
                trackingStatus = status,
                trackedStatuses = (observed + status).toSet(),
                lastTrackingUpdate = now,
            )
        }
    }

    /**
     * [setTrackerStatus] plus an immediate refresh of the shipment from the new tracker data — the
     * simulation-side replacement for driving tracker progression through the EasyPost webhook
     * simulator. The refresh fake consumes the published event and advances the shipment.
     */
    fun advanceTrackerStatus(
        shipmentToken: Token<SHIPMENT>,
        status: TrackingStatus,
        estimatedDeliveryDate: DateTime? = null,
    ) {
        setTrackerStatus(shipmentToken, status, estimatedDeliveryDate)
        eventBus.simulatePublish(RefreshShipmentFromTrackingEvent(shipmentToken = shipmentToken, delayHours = 0))
        // A pushed tracker event for a shipment without a vendor shipment id (SOYO, 3PB,
        // auto-reimbursement) also makes the shipping service's EasyPostTrackerEventJobHandler
        // publish a FetchShipmentDataEvent; mirror it so the monolith's measurement-fetch flow
        // keeps its trigger. Routine refresh polls do not publish it, matching the legacy
        // webhook-vs-poll split.
        val fixtureShipment = serviceEventFixture.singleShipmentOrNull(shipmentToken)
        if (fixtureShipment == null || !isBoughtShipment(fixtureShipment)) {
            eventBus.simulatePublish(FetchShipmentDataEvent(listOf(shipmentToken)))
        }
    }

    private fun getOrCreateTracker(request: GetOrCreateShipmentTrackerRpcRequest): ShipmentTracker? {
        val shipmentTrackingData = request.shipmentTrackingData ?: return null
        if (!shouldCreateShipmentTracker(shipmentTrackingData)) return null

        val trackingCode = shipmentTrackingData.trackingCode?.takeIf { it.isNotBlank() } ?: return null
        val lifecycle = TestShippingTrackingFixtures.trackedStatusesFor(trackingCode).toList()
        // An ERROR terminal status means the tracking code does not map to a valid tracker.
        if (lifecycle.last() == TrackingStatus.ERROR) return null
        val carrier = resolveShipmentCarrier(request, shipmentTrackingData)
        if (hasCarrierMismatch(trackingCode, carrier)) return null

        val now = serviceEventFixture.clock.currentDateTime()
        val shipmentToken = shipmentTrackingData.shipmentToken?.toToken<SHIPMENT>()
        // "Bought" = the label was purchased through the vendor, so no carrier scans exist until the
        // parcel is handed over. The fixture's fulfillment method is authoritative (3PB shipments set
        // isShipWithFaire but their brand-provided codes are trackable immediately); for shipments the
        // fixture never saw (legacy in-process SWF buys) the poll request's flags are all we have.
        val fixtureShipment = shipmentToken?.let { serviceEventFixture.singleShipmentOrNull(it) }
        val bought = if (fixtureShipment != null) {
            isBoughtShipment(fixtureShipment)
        } else {
            shipmentTrackingData.isShipWithFaire == true ||
                !shipmentTrackingData.vendorShipmentId.isNullOrBlank()
        }

        // Prefer the shipment token: test fixtures routinely reuse one vendor tracker id across several
        // shipments, so the shipment token is the only reliable identity for the polled shipment's tracker.
        val existing = shipmentToken?.let { serviceEventFixture.shipmentTrackerForShipmentOrNull(it) }
            ?: shipmentTrackingData.vendorTrackerId
                ?.let { serviceEventFixture.shipmentTrackerByVendorTrackerIdOrNull(it) }
            ?: serviceEventFixture.shipmentTrackerByTrackingCodeOrNull(trackingCode)
        if (existing != null && existing.trackingCode == trackingCode) {
            return autoAdvancedForElapsedTime(existing, now, bought).toShipmentTracker(now)
        }

        val observed = autoAdvancedStatuses(
            shipmentToken = shipmentToken,
            trackingCode = trackingCode,
            observed = lifecycle.takeWhile { it != TrackingStatus.IN_TRANSIT }.ifEmpty { lifecycle.take(1) },
            now = now,
            bought = bought,
        )
        val trackingCarrier = carrier?.toShipmentTrackingCarrier()
            ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN
        val vendorTrackerId = shipmentTrackingData.vendorTrackerId?.takeIf { it.isNotBlank() }
            ?: defaultVendorTrackerId(trackingCode)
        // A tokenless validation poll must not be recorded, or it would shadow the real shipment's
        // tracker — which is created (with its shipment token) when polled by the refresh flow.
        if (shipmentToken == null) {
            return buildShipmentTracker(
                shipmentToken = null,
                trackingCode = trackingCode,
                carrier = trackingCarrier,
                vendorTrackerId = vendorTrackerId,
                vendorShipmentId = shipmentTrackingData.vendorShipmentId,
                observed = observed,
                trackingUrl = TestShippingTrackingFixtures.publicTrackingUrlFor(trackingCode),
                now = now,
            )
        }
        return serviceEventFixture.createShipmentTracker(
            shipmentToken = shipmentToken,
            trackingStatus = observed.last(),
            trackingUrl = TestShippingTrackingFixtures.publicTrackingUrlFor(trackingCode),
            trackingCode = trackingCode,
            carrier = trackingCarrier,
            vendor = ShipmentTrackingVendor.EASY_POST,
            trackedStatuses = observed.toSet(),
            lastTrackingUpdate = now,
            vendorTrackerId = vendorTrackerId,
        ).toShipmentTracker(now)
    }

    /**
     * Every poll reflects the tracking code's full lifecycle, mirroring FakeEasyPostServiceApi's
     * back-dated scan histories — a shipment created with a terminal fake code advances synchronously
     * on its first refresh poll. The exception is bought (vendor-label) shipments: their
     * vendor-assigned codes stay pre-transit until delivery 7 days after creation (anchored at the
     * first poll when the fake buy servers never saw the shipment); only an explicit fake tracking
     * code (a test opting into specific behavior) advances them sooner. A [statusFloors] entry set
     * via [setTrackerStatus] overrides everything.
     */
    private fun autoAdvancedStatuses(
        shipmentToken: Token<SHIPMENT>?,
        trackingCode: String,
        observed: List<TrackingStatus>,
        now: DateTime,
        bought: Boolean,
    ): List<TrackingStatus> {
        var advanced = observed
        val lifecycle = TestShippingTrackingFixtures.trackedStatusesFor(trackingCode).toList()
        val manual = shipmentToken != null && shipmentToken in manuallyControlled
        val heldPreTransitUntilDelivery =
            bought && trackingCode !in TestShippingTrackingFixtures.FAKE_TRACKING_CODES
        if (!manual && rank(advanced.last()) < rank(lifecycle.last())) {
            advanced = if (heldPreTransitUntilDelivery) {
                // Bought shipments still report pre-transit scans while held (FakeEasyPostServiceApi
                // reported `pre_transit`, never `unknown`, for bought shipments).
                val preTransitCap = lifecycle.takeWhile { rank(it) < rank(TrackingStatus.IN_TRANSIT) }
                    .ifEmpty { lifecycle.take(1) }
                if (rank(advanced.last()) < rank(preTransitCap.last())) preTransitCap else advanced
            } else {
                lifecycle
            }
        }
        if (!manual && bought && shipmentToken != null) {
            val anchor = anchors.getOrRecordShipmentCreated(shipmentToken, now)
            if (!now.isBefore(anchor.plusDays(BOUGHT_SHIPMENT_DELIVERY_DAYS)) &&
                rank(advanced.last()) < rank(TrackingStatus.DELIVERED)
            ) {
                advanced = (advanced + BOUGHT_DELIVERY_PROGRESSION).distinct()
            }
        }
        val floor = shipmentToken?.let { statusFloors[it] }
        if (floor != null && rank(advanced.last()) < rank(floor)) {
            advanced = (lifecycle.takeWhile { rank(it) < rank(floor) } + floor).distinct()
        }
        return advanced
    }

    private fun autoAdvancedForElapsedTime(
        event: ShipmentTrackerEvent,
        now: DateTime,
        bought: Boolean,
    ): ShipmentTrackerEvent {
        val trackingCode = event.trackingCode ?: return event
        val observed = event.orderedObservedStatuses()
        val advanced = autoAdvancedStatuses(event.token, trackingCode, observed, now, bought)
        if (advanced == observed) return event
        val trackerToken = event.shipmentTrackerToken ?: return event
        return serviceEventFixture.updateShipmentTracker(trackerToken) {
            it.copy(
                trackingStatus = advanced.last(),
                trackedStatuses = advanced.toSet(),
                lastTrackingUpdate = now,
            )
        }
    }

    private fun createTrackerCappedAt(
        shipmentToken: Token<SHIPMENT>,
        status: TrackingStatus,
        now: DateTime,
    ): ShipmentTrackerEvent {
        val shipmentEvent = checkNotNull(serviceEventFixture.singleShipmentOrNull(shipmentToken)) {
            "No fixture shipment exists for $shipmentToken to advance a tracker for"
        }
        val trackingCode = checkNotNull(shipmentEvent.trackingCode?.takeIf { it.isNotBlank() }) {
            "Shipment $shipmentToken has no tracking code to track"
        }
        val lifecycle = TestShippingTrackingFixtures.trackedStatusesFor(trackingCode).toList()
        val observed = (lifecycle.takeWhile { rank(it) < rank(status) } + status).distinct()
        return serviceEventFixture.createShipmentTracker(
            shipmentToken = shipmentToken,
            trackingStatus = observed.last(),
            trackingUrl = TestShippingTrackingFixtures.publicTrackingUrlFor(trackingCode),
            trackingCode = trackingCode,
            carrier = shipmentEvent.provider?.toShipmentTrackingCarrier()
                ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
            vendor = ShipmentTrackingVendor.EASY_POST,
            trackedStatuses = observed.toSet(),
            lastTrackingUpdate = now,
            vendorTrackerId = shipmentEvent.easyPostTrackerId?.takeIf { it.isNotBlank() }
                ?: defaultVendorTrackerId(trackingCode),
        )
    }

    private fun ShipmentTrackerEvent.toShipmentTracker(now: DateTime): ShipmentTracker {
        val trackingCode = trackingCode.orEmpty()
        return buildShipmentTracker(
            shipmentToken = token,
            trackingCode = trackingCode,
            carrier = carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
            vendorTrackerId = vendorTrackerId ?: defaultVendorTrackerId(trackingCode),
            vendorShipmentId = serviceEventFixture.singleShipmentOrNull(token)?.easyPostShipmentId,
            observed = orderedObservedStatuses(),
            trackingUrl = trackingUrl ?: TestShippingTrackingFixtures.publicTrackingUrlFor(trackingCode),
            now = now,
        )
    }

    private fun buildShipmentTracker(
        shipmentToken: Token<SHIPMENT>?,
        trackingCode: String,
        carrier: ShipmentTrackingCarrier,
        vendorTrackerId: String,
        vendorShipmentId: String?,
        observed: List<TrackingStatus>,
        trackingUrl: String,
        now: DateTime,
    ): ShipmentTracker {
        val trackingDetails = deriveTrackingDetails(trackingCode, observed, now)
        return ShipmentTracker(
            trackingCode = trackingCode,
            carrier = carrier,
            vendor = ShipmentTrackingVendor.EASY_POST,
            vendorTrackerId = vendorTrackerId,
            vendorShipmentId = vendorShipmentId,
            trackingDetails = trackingDetails,
            trackingUrl = trackingUrl,
            status = observed.last(),
            estimatedDeliveryDate = estimatedDeliveryDate(shipmentToken, trackingCode, observed, now)
                ?.toString(),
        )
    }

    /**
     * Scan history derived deterministically from the observed statuses, back-dated the way
     * `FakeEasyPostServiceApi` back-dates fake-code scan histories so timestamp-sensitive consumers
     * (e.g. failed/returned detection) see plausible past scans.
     */
    private fun deriveTrackingDetails(
        trackingCode: String,
        observed: List<TrackingStatus>,
        now: DateTime,
    ): List<ShipmentTrackingDetail> {
        var detailTime: DateTime
        val incrementDayEveryEvent: Boolean
        when {
            trackingCode == TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT_2_DAYS_AFTER_CURRENT_TIME -> {
                detailTime = now.plusDays(2)
                incrementDayEveryEvent = false
            }
            trackingCode !in TestShippingTrackingFixtures.FAKE_TRACKING_CODES ||
                trackingCode == TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT_AT_CURRENT_TIME -> {
                detailTime = now
                incrementDayEveryEvent = false
            }
            else -> {
                detailTime = now.minusDays(BACKDATED_SCAN_HISTORY_DAYS)
                incrementDayEveryEvent = true
            }
        }
        // Only the code's own scan history rides the back-dated ladder. Statuses beyond it (test-API
        // advancement, bought-shipment delivery) are fresh carrier updates, stamped at poll time —
        // the way the EasyPost webhook simulator stamped its events.
        val codeLifecycle = TestShippingTrackingFixtures.trackedStatusesFor(trackingCode)
        return observed.map { status ->
            if (status !in codeLifecycle) {
                return@map ShipmentTrackingDetail(status = status, updatedAt = now.toString())
            }
            val detail = ShipmentTrackingDetail(status = status, updatedAt = detailTime.toString())
            if (incrementDayEveryEvent) detailTime = detailTime.plusDays(1)
            detail
        }
    }

    /**
     * FakeEasyPostServiceApi only generates an ETA for a fixed set of fake codes — the ETA is the
     * back-dated scan ladder's next slot. All other codes (including generic and
     * `..._AT_CURRENT_TIME` codes) and statuses added through the test APIs report none (pass an
     * explicit ETA to [setTrackerStatus] instead).
     */
    private fun estimatedDeliveryDate(
        shipmentToken: Token<SHIPMENT>?,
        trackingCode: String,
        observed: List<TrackingStatus>,
        now: DateTime,
    ): DateTime? {
        val etaOverride = shipmentToken?.let { anchors.deliveryEtaOrNull(it) }
        if (etaOverride != null) return etaOverride
        when (trackingCode) {
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT_ETA_EPOCH ->
                return DateTimes.fromMillis(0L)
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_IN_TRANSIT,
            TestShippingTrackingFixtures.ANOTHER_FAKE_TRACKING_CODE_IN_TRANSIT,
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_RETURN,
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_FAILURE,
            TestShippingTrackingFixtures.FAKE_TRACKING_CODE_DELIVERED,
            -> Unit
            else -> return null
        }
        if (rank(observed.last()) < rank(TrackingStatus.IN_TRANSIT)) return null
        val codeLifecycle = TestShippingTrackingFixtures.trackedStatusesFor(trackingCode)
        return now.minusDays(BACKDATED_SCAN_HISTORY_DAYS)
            .plusDays(observed.count { it in codeLifecycle })
    }

    private fun shouldCreateShipmentTracker(shipmentTrackingData: ShipmentTrackingData): Boolean =
        FakeShipmentTrackerCreationPolicy.shouldCreateShipmentTracker(
            settings = settings,
            trackingCode = shipmentTrackingData.trackingCode,
            handDelivered = false,
            brandProvidedCarrier = shipmentTrackingData.brandProvidedCarrier,
            providerName = null,
        )

    private fun resolveShipmentCarrier(
        request: GetOrCreateShipmentTrackerRpcRequest,
        shipmentTrackingData: ShipmentTrackingData,
    ): ShipmentCarrier? {
        return ShipmentCarrier.fromShipmentTrackingCarrier(request.shipmentCarrier)
            ?: ShipmentCarrier.carrierFromString(shipmentTrackingData.carrier)
    }

    private fun hasCarrierMismatch(trackingCode: String, carrier: ShipmentCarrier?): Boolean = when (trackingCode) {
        TestShippingTrackingFixtures.FAKE_UPS_TRACKING_CODE -> carrier != ShipmentCarrier.UPS
        TestShippingTrackingFixtures.FAKE_ROYAL_MAIL_TRACKING_CODE -> carrier != ShipmentCarrier.ROYAL_MAIL
        TestShippingTrackingFixtures.FAKE_DPD_TRACKING_CODE,
        TestShippingTrackingFixtures.FAKE_FULL_DPD_TRACKING_CODE,
        -> carrier != ShipmentCarrier.DPDUK
        else -> false
    }

    private fun isBoughtShipment(shipmentEvent: ShipmentEvent): Boolean {
        return shipmentEvent.easyPostShipmentId != null ||
            shipmentEvent.fulfillmentMethod == Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
    }

    private fun ShipmentTrackerEvent.orderedObservedStatuses(): List<TrackingStatus> =
        (trackedStatuses?.takeIf { it.isNotEmpty() } ?: setOf(trackingStatus)).sortedBy { rank(it) }

    private fun defaultVendorTrackerId(trackingCode: String): String =
        "trk_${trackingCode.filter { it.isLetterOrDigit() }.take(24).ifBlank { "test" }}"

    private fun trackingCodesMatch(existing: String?, requested: String?): Boolean {
        return when {
            existing == null && requested == null -> true
            existing == null || requested == null -> false
            else -> existing.equals(requested, ignoreCase = true)
        }
    }
}

private fun rank(status: TrackingStatus): Int = when (status) {
    TrackingStatus.UNKNOWN -> 0
    TrackingStatus.PRE_TRANSIT -> 1
    TrackingStatus.IN_TRANSIT -> 2
    TrackingStatus.OUT_FOR_DELIVERY -> 3
    else -> 4
}
