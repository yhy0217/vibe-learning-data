@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_ISSUE
import com.faire.common.TokenType.SHIPMENT_TRACKER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.shipping.api.ShipmentIssueType
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShipmentIssueEvent
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipments.hasAlreadyBeen
import com.faire.shipments.hasFinalizedCosts
import com.faire.shipments.jobs.waitsOnCarrierData
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.client.TestShippingTrackingFixtures.DEFAULT_TRACKING_URL
import com.faire.shipping.client.TestShippingTrackingFixtures.FAKE_SHIPPING_LABEL_URL
import com.faire.shipping.client.TestShippingTrackingFixtures.FAKE_TRACKING_CODE_PRE_TRANSIT
import com.faire.shipping.proto.ShipmentToAdvance
import com.faire.shipping.proto.ShipmentToUpdate
import org.joda.time.DateTime

private val SHIPMENT_EVENTS by ServiceEventFixture.eventIdentifier<Token<SHIPMENT>, ShipmentEvent>()

// Shipment-issue replication is keyed by the issue's own token; a shipment can have several issues.
private val SHIPMENT_ISSUE_EVENTS by ServiceEventFixture.eventIdentifier<Token<SHIPMENT_ISSUE>, ShipmentIssueEvent>()

// Shipment-tracker replication is keyed by the tracker row token; the owning shipment is carried as token.
private val SHIPMENT_TRACKER_EVENTS by ServiceEventFixture.eventIdentifier<Token<SHIPMENT_TRACKER>, ShipmentTrackerEvent>()

fun ServiceEventFixture.createReturnShipment(
    shipmentToken: Token<SHIPMENT> = tokenGenerator.generateToken(SHIPMENT),
    owningEntityIdentifier: Token<*>? = null,
    state: ShipmentState.State = ShipmentState.State.NEW,
    inTransitAt: DateTime? = null,
    deliveredAt: DateTime? = null,
    easyPostShipmentId: String = "shp_${shipmentToken.id}",
    trackingCode: String = FAKE_TRACKING_CODE_PRE_TRANSIT,
    shippingLabelUrl: String = FAKE_SHIPPING_LABEL_URL,
    provider: ShipmentCarrier? = ShipmentCarrier.FEDEX,
    service: String? = "FEDEX_GROUND",
    reportedCostBrandMinor: Long? = 0L,
): ShipmentEvent = createEvent(SHIPMENT_EVENTS, shipmentToken) {
    ShipmentEvent(
        token = shipmentToken,
        version = 1L,
        state = state,
        inTransitAt = inTransitAt,
        deliveredAt = deliveredAt,
        owningEntityIdentifier = owningEntityIdentifier,
        easyPostShipmentId = easyPostShipmentId,
        trackingCode = trackingCode,
        normalizedTrackingCode = trackingCode.normalizeForTrackingCodeLookup(),
        shippingLabelUrl = shippingLabelUrl,
        provider = provider,
        service = service,
        fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
        labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
        isShipWithFaire = false,
        reportedCostBrandMinor = reportedCostBrandMinor,
    )
}

fun ServiceEventFixture.createBuybackShipment(
    shipmentToken: Token<SHIPMENT> = tokenGenerator.generateToken(SHIPMENT),
    owningEntityIdentifier: Token<*>? = null,
    state: ShipmentState.State = ShipmentState.State.NEW,
    inTransitAt: DateTime? = null,
    deliveredAt: DateTime? = null,
    easyPostShipmentId: String = "shp_${shipmentToken.id}",
    trackingCode: String = FAKE_TRACKING_CODE_PRE_TRANSIT,
    shippingLabelUrl: String = FAKE_SHIPPING_LABEL_URL,
    provider: ShipmentCarrier? = ShipmentCarrier.FEDEX,
    service: String? = "FEDEX_GROUND",
    reportedCostBrandMinor: Long? = 0L,
): ShipmentEvent = createEvent(SHIPMENT_EVENTS, shipmentToken) {
    ShipmentEvent(
        token = shipmentToken,
        version = 1L,
        state = state,
        inTransitAt = inTransitAt,
        deliveredAt = deliveredAt,
        owningEntityIdentifier = owningEntityIdentifier,
        easyPostShipmentId = easyPostShipmentId,
        trackingCode = trackingCode,
        normalizedTrackingCode = trackingCode.normalizeForTrackingCodeLookup(),
        shippingLabelUrl = shippingLabelUrl,
        provider = provider,
        service = service,
        fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
        labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
        isShipWithFaire = false,
        reportedCostBrandMinor = reportedCostBrandMinor,
    )
}

/**
 * Outbound (brand-order) shipment created via the `CreateShipments` RPC. Unlike the return and
 * buyback helpers, the fulfillment method, label purchaser, and carrier are threaded from the
 * request rather than fixed, because `CreateShipments` demuxes each shipment by fulfillment method.
 */
fun ServiceEventFixture.createOutboundShipment(
    shipmentToken: Token<SHIPMENT> = tokenGenerator.generateToken(SHIPMENT),
    owningEntityIdentifier: Token<*>? = null,
    originAddressToken: Token<ADDRESS>? = null,
    destinationAddressToken: Token<ADDRESS>? = null,
    state: ShipmentState.State = ShipmentState.State.NEW,
    inTransitAt: DateTime? = null,
    deliveredAt: DateTime? = null,
    deliveryEtaAt: DateTime? = null,
    returnedAt: DateTime? = null,
    easyPostShipmentId: String? = null,
    easyPostTrackerId: String? = null,
    easyPostTracker: EasyPostTracker? = null,
    trackingCode: String? = FAKE_TRACKING_CODE_PRE_TRANSIT,
    shippingLabelUrl: String? = FAKE_SHIPPING_LABEL_URL,
    provider: ShipmentCarrier? = ShipmentCarrier.FEDEX,
    brandProvidedShippingProviderName: String? = null,
    service: String? = "FEDEX_GROUND",
    fulfillmentMethod: Shipment.FulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
    labelPurchasedBy: Shipment.LabelPurchasedBy = defaultLabelPurchasedBy(fulfillmentMethod),
    handDelivered: Boolean = false,
    isShipWithFaire: Boolean = defaultIsShipWithFaire(fulfillmentMethod),
    reportedCostBrandMinor: Long? = 0L,
    packagingAndHandlingFeeBrandMinor: Long? = null,
    brandCurrency: String? = "USD",
    retailerCurrency: String = "USD",
    coveredCostShownBrandMinor: Long = 0,
    faireCostBrandMinor: Long? = null,
    faireCostUsdMinor: Long? = null,
    // Production shipments have no tracking status until a tracker update sets one; the tracker row
    // created below still defaults its own status to UNKNOWN.
    trackingStatus: Shipment.TrackingStatus? = null,
    incoterm: EasyPostShipment.Options.Incoterms? = null,
    vendorReference: String? = null,
    shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null,
    palletCount: Int? = null,
    shipmentType: Shipment.ShipmentType = Shipment.ShipmentType.PARCEL,
    trackingCodeUpdatedAt: DateTime? = null,
    cancelledAt: DateTime? = null,
): ShipmentEvent {
    val resolvedTrackingStatus = easyPostTracker?.status?.toShipmentTrackingStatus()
        ?: trackingStatus

    val shipmentEvent = createEvent(SHIPMENT_EVENTS, shipmentToken) {
        ShipmentEvent(
            token = shipmentToken,
            version = 1L,
            state = state,
            inTransitAt = inTransitAt,
            deliveredAt = deliveredAt,
            deliveryEtaAt = deliveryEtaAt,
            returnedAt = returnedAt,
            owningEntityIdentifier = owningEntityIdentifier,
            originAddressToken = originAddressToken,
            destinationAddressToken = destinationAddressToken,
            easyPostShipmentId = easyPostShipmentId,
            easyPostTrackerId = easyPostTrackerId,
            easyPostTracker = easyPostTracker,
            trackingCode = trackingCode,
            normalizedTrackingCode = trackingCode?.normalizeForTrackingCodeLookup(),
            shippingLabelUrl = shippingLabelUrl,
            provider = provider,
            brandProvidedShippingProviderName = brandProvidedShippingProviderName,
            service = service,
            fulfillmentMethod = fulfillmentMethod,
            labelPurchasedBy = labelPurchasedBy,
            handDelivered = handDelivered,
            isShipWithFaire = isShipWithFaire,
            reportedCostBrandMinor = reportedCostBrandMinor,
            packagingAndHandlingFeeBrandMinor = packagingAndHandlingFeeBrandMinor,
            brandCurrency = brandCurrency,
            retailerCurrency = retailerCurrency,
            coveredCostShownBrandMinor = coveredCostShownBrandMinor,
            faireCostBrandMinor = faireCostBrandMinor,
            faireCostUsdMinor = faireCostUsdMinor,
            trackingStatus = resolvedTrackingStatus,
            incoterm = incoterm,
            vendorReference = vendorReference,
            shippingLabelPrintingPreference = shippingLabelPrintingPreference,
            palletCount = palletCount,
            shipmentType = shipmentType,
            trackingCodeUpdatedAt = trackingCodeUpdatedAt,
            cancelledAt = cancelledAt,
        )
    }

    if (easyPostTracker != null) {
        val trackerStatus = resolvedTrackingStatus ?: Shipment.TrackingStatus.UNKNOWN
        createShipmentTracker(
            shipmentToken = shipmentToken,
            trackingStatus = trackerStatus,
            trackingUrl = easyPostTracker.public_url,
            trackingCode = easyPostTracker.tracking_code ?: trackingCode,
            carrier = easyPostTracker.toShipmentTrackingCarrier(provider),
            trackedStatuses = easyPostTracker.trackedStatuses(trackerStatus),
            vendorTrackerId = easyPostTracker.id,
        )
    }

    return shipmentEvent
}

private fun defaultLabelPurchasedBy(
    fulfillmentMethod: Shipment.FulfillmentMethod,
): Shipment.LabelPurchasedBy {
    return if (defaultIsShipWithFaire(fulfillmentMethod)) {
        Shipment.LabelPurchasedBy.FAIRE
    } else {
        Shipment.LabelPurchasedBy.BRAND
    }
}

private fun defaultIsShipWithFaire(
    fulfillmentMethod: Shipment.FulfillmentMethod,
): Boolean {
    return fulfillmentMethod == Shipment.FulfillmentMethod.SHIP_WITH_FAIRE ||
        fulfillmentMethod == Shipment.FulfillmentMethod.THIRD_PARTY_BILLING ||
        fulfillmentMethod == Shipment.FulfillmentMethod.FULFILLED_BY_FAIRE
}

/**
 * Applies a `ShipmentToUpdate` (from the `UpdateShipments` / `FinalizeShipmentCosts` RPCs) onto the
 * stored shipment event and republishes it as a full snapshot, mirroring
 * `ShipmentEntityWriter.updateShipment`: cost, provider, tracking code, EasyPost id, label,
 * carrier service, measurements, and in-transit / delivered state advancement are stamped onto the
 * existing event. The shipment must already have been created through this fixture (e.g. via
 * [createOutboundShipment]).
 *
 * A field absent from the request leaves the stored value untouched, because the replication
 * consumer overwrites every column from the snapshot (`DbShipment.sync`); a sparse event would null
 * out fields the update never touched.
 */
fun ServiceEventFixture.applyShipmentUpdate(request: ShipmentToUpdate): ShipmentEvent {
    val shipmentToken = checkNotNull(request.shipmentToken) {
        "shipmentToken is required on ShipmentToUpdate"
    }.toToken<SHIPMENT>()

    return updateShipment(shipmentToken) { it.withShipmentUpdate(request, clock.currentDateTime()) }
}

/**
 * Applies a batch of `ShipmentToAdvance`s (from the `AdvanceShipments` RPC) onto stored shipment
 * events, mirroring `AdvanceShipmentsRPCAction` → `RealShipmentAdvancer.advance`.
 *
 * Advances for the same shipment are folded in request order and published **once** at the final
 * state, so downstream consumers never observe intermediate snapshots mid-request. Returns one
 * [ShipmentEvent] per input advance (the final event for that shipment), in input order. Shipments
 * must already exist in this fixture (e.g. via [createOutboundShipment]).
 */
fun ServiceEventFixture.applyShipmentAdvances(requests: List<ShipmentToAdvance>): List<ShipmentEvent> {
    if (requests.isEmpty()) return listOf()

    val now = clock.currentDateTime()
    val advancesByToken = requests.groupBy { request ->
        checkNotNull(request.shipmentToken) {
            "shipmentToken is required on ShipmentToAdvance"
        }.toToken<SHIPMENT>()
    }

    val finalByToken = advancesByToken.mapValues { (token, advances) ->
        updateShipment(token) { existing ->
            advances.fold(existing) { event, advance -> event.advancedBy(advance, now) }
        }
    }

    return requests.map { request ->
        finalByToken.getValue(request.shipmentToken!!.toToken())
    }
}

/**
 * Pure application of one [ShipmentToUpdate] onto a [ShipmentEvent], mirroring
 * `ShipmentEntityWriter.updateShipment`. Does not publish.
 */
internal fun ShipmentEvent.withShipmentUpdate(request: ShipmentToUpdate, now: DateTime): ShipmentEvent {
    var next = this

    // Mirrors DbShipment.setCost: each cost is written only when the request carries it.
    val costUpdate = request.costUpdate
    if (costUpdate != null) {
        next = next.copy(
            coveredCostShownBrandMinor = costUpdate.coveredCostShownToBrand?.amountCents
                ?: next.coveredCostShownBrandMinor,
            reportedCostBrandMinor = costUpdate.reportedBrandCost?.amountCents
                ?: next.reportedCostBrandMinor,
            packagingAndHandlingFeeBrandMinor = costUpdate.packagingAndHandlingBrandCost?.amountCents
                ?: next.packagingAndHandlingFeeBrandMinor,
        )
    }

    // Provider and brand-provided provider name are mutually exclusive, as in `applyShipmentInformation`.
    if (!request.provider.isNullOrEmpty()) {
        next = next.copy(
            provider = ShipmentCarrier.fromClientString(request.provider),
            brandProvidedShippingProviderName = null,
        )
    } else if (!request.brandProvidedShippingProviderName.isNullOrEmpty()) {
        next = next.copy(
            provider = null,
            brandProvidedShippingProviderName = request.brandProvidedShippingProviderName,
        )
    }

    val trackingCode = request.trackingCode
    if (!trackingCode.isNullOrEmpty() && trackingCode.trim { it <= ' ' } != next.trackingCode) {
        next = next.copy(
            trackingCode = trackingCode,
            normalizedTrackingCode = trackingCode.normalizeForTrackingCodeLookup(),
            trackingCodeUpdatedAt = now,
        )
    }

    val easyPostSourceShipment = request.easyPostSourceShipment
    if (easyPostSourceShipment != null && !easyPostSourceShipment.id.isNullOrEmpty()) {
        next = next.copy(easyPostShipmentId = easyPostSourceShipment.id)
    }

    if (!request.shippingLabelUrl.isNullOrEmpty()) {
        next = next.copy(shippingLabelUrl = request.shippingLabelUrl)
    }

    val deliveryEtaAt = request.deliveryEtaAt
    if (deliveryEtaAt != null) {
        next = next.copy(deliveryEtaAt = deliveryEtaAt.toDateTime())
    }

    val returnedAt = request.returnedAt
    if (returnedAt != null) {
        next = next.copy(returnedAt = returnedAt.toDateTime())
    }

    // `applyService`: persist only when the carrier service is not already set;
    // mismatches are logged as warnings in production but the existing value wins.
    val service = request.service
    if (service != null && next.service == null) {
        next = next.copy(service = service)
    }

    val trackingCodeHasAssociatedShipments = request.trackingCodeHasAssociatedShipments
    if (trackingCodeHasAssociatedShipments != null) {
        next = next.copy(trackingCodeHasAssociatedShipments = trackingCodeHasAssociatedShipments)
    }

    val retailerCurrency = request.retailerCurrency
    if (!retailerCurrency.isNullOrEmpty()) {
        next = next.copy(retailerCurrency = retailerCurrency)
    }

    val palletCount = request.palletCount
    if (palletCount != null) {
        next = next.copy(palletCount = palletCount)
    }

    val shipmentType = request.shipmentType
    if (shipmentType != null && shipmentType != Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN) {
        next = next.copy(shipmentType = shipmentType)
    }

    val inTransitAt = request.inTransitAt
    if (inTransitAt != null) {
        next = next.advancedToInTransit(inTransitAt.toDateTime())
    }

    val deliveredAt = request.deliveredAt
    if (deliveredAt != null) {
        next = next.advancedToDelivered(deliveredAt.toDateTime())
    }

    return next
}

/**
 * Pure advancement of a [ShipmentEvent] for one [ShipmentToAdvance], mirroring
 * `RealShipmentAdvancer.advance`. Does not publish.
 */
internal fun ShipmentEvent.advancedBy(request: ShipmentToAdvance, now: DateTime): ShipmentEvent {
    val targetState = checkNotNull(request.targetState) {
        "targetState is required on ShipmentToAdvance"
    }
    return when (targetState) {
        ShipmentState.State.SHIPMENT_COSTS_FINALIZED ->
            advancedToCostsFinalized(now)
        ShipmentState.State.IN_TRANSIT -> {
            val timestamp = requireNotNull(request.timestampMillis) {
                "timestampMillis is required when advancing to IN_TRANSIT"
            }.toDateTime()
            advancedToInTransit(timestamp)
        }
        ShipmentState.State.DELIVERED -> {
            val timestamp = requireNotNull(request.timestampMillis) {
                "timestampMillis is required when advancing to DELIVERED"
            }.toDateTime()
            advancedToDelivered(timestamp)
        }
        ShipmentState.State.STATE_UNKNOWN,
        ShipmentState.State.NEW,
        ShipmentState.State.IN_TRANSIT_RETURN,
        ShipmentState.State.RETURNED,
        -> throw IllegalArgumentException(
            "Unsupported targetState for ShipmentAdvancer.advance: $targetState",
        )
    }
}

/**
 * Mirrors `RealShipmentAdvancer.advanceToInTransit`: stamps the in-transit timestamp, moves the state
 * to `IN_TRANSIT`, and then finalizes costs unless the shipment is still waiting on carrier data.
 */
private fun ShipmentEvent.advancedToInTransit(at: DateTime): ShipmentEvent =
    copy(inTransitAt = at, state = state.advancedTo(ShipmentState.State.IN_TRANSIT)).maybeFinalizeCosts()

/**
 * Mirrors `RealShipmentAdvancer.advanceToDelivered`: a delivery with no prior in-transit timestamp
 * passes through in-transit first. Shipments still waiting on carrier data stop at `IN_TRANSIT` with
 * `deliveredAt` recorded; everything else advances to `DELIVERED`.
 */
internal fun ShipmentEvent.advancedToDelivered(at: DateTime): ShipmentEvent {
    val withInTransit = if (inTransitAt == null) advancedToInTransit(at) else this
    val delivered = withInTransit.copy(deliveredAt = at)
    return if (delivered.isWaitingOnCarrierData()) {
        delivered
    } else {
        delivered.copy(state = delivered.state.advancedTo(ShipmentState.State.DELIVERED))
    }
}

/**
 * Mirrors `RealShipmentAdvancer.advanceToCostsFinalized`: backfills `inTransitAt` when absent, then
 * moves to `SHIPMENT_COSTS_FINALIZED`. Unlike [maybeFinalizeCosts], this path does **not** skip
 * shipments waiting on carrier data — explicit cost finalization is how those shipments leave
 * `IN_TRANSIT`.
 */
internal fun ShipmentEvent.advancedToCostsFinalized(now: DateTime): ShipmentEvent {
    if (state.hasAlreadyBeen(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)) return this
    val withInTransit = if (inTransitAt == null) copy(inTransitAt = now) else this
    return withInTransit.copy(state = ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
}

/**
 * Mirrors the incidental cost-finalization step inside `RealShipmentAdvancer.advanceToInTransit`:
 * shipments not waiting on carrier data advance to `SHIPMENT_COSTS_FINALIZED` once in transit;
 * those already past it (or still waiting on carrier data) are left as-is.
 */
private fun ShipmentEvent.maybeFinalizeCosts(): ShipmentEvent =
    if (isWaitingOnCarrierData() || state.hasAlreadyBeen(ShipmentState.State.SHIPMENT_COSTS_FINALIZED)) {
        this
    } else {
        copy(state = ShipmentState.State.SHIPMENT_COSTS_FINALIZED)
    }

/**
 * Mirrors `DbShipmentReplicatedView.isWaitingOnCarrierData`: auto-reimbursement and third-party-billing
 * shipments stay in transit until their carrier data finalizes costs.
 */
private fun ShipmentEvent.isWaitingOnCarrierData(): Boolean =
    fulfillmentMethod.waitsOnCarrierData() && !state.hasFinalizedCosts()

/**
 * Mirrors the shipment state machine's "states only progress forward" rule by returning [target]
 * when [this] has not yet reached it, and [this] otherwise.
 */
private fun ShipmentState.State.advancedTo(target: ShipmentState.State): ShipmentState.State =
    if (hasAlreadyBeen(target)) this else target

fun ServiceEventFixture.singleShipmentOrNull(token: Token<SHIPMENT>): ShipmentEvent? =
    getEventOrNull(SHIPMENT_EVENTS, token)

fun ServiceEventFixture.requireShipment(token: Token<SHIPMENT>): ShipmentEvent =
    checkNotNull(singleShipmentOrNull(token)) { "Shipment ${token.id} not found in ServiceEventFixture" }

fun ServiceEventFixture.getShipmentEvents(): Collection<ShipmentEvent> =
    getEvents(SHIPMENT_EVENTS)

/**
 * Update the stored [ShipmentEvent] for [shipmentToken] via [eventModifier], then republish.
 * Mirrors the replication path: a service-side write to the shipment publishes a new
 * `ShipmentEvent`, and downstream consumers see the modified event.
 */
fun ServiceEventFixture.updateShipment(
    shipmentToken: Token<SHIPMENT>,
    eventModifier: (event: ShipmentEvent) -> ShipmentEvent,
): ShipmentEvent = updateEvent(SHIPMENT_EVENTS, shipmentToken) { event ->
    withMostValidShipmentTracker(eventModifier(event))
}

fun ServiceEventFixture.createShipmentTracker(
    shipmentToken: Token<SHIPMENT>,
    token: Token<SHIPMENT_TRACKER> = tokenGenerator.generateToken(SHIPMENT_TRACKER),
    version: Long = 1L,
    trackingStatus: Shipment.TrackingStatus = Shipment.TrackingStatus.IN_TRANSIT,
    trackingUrl: String? = DEFAULT_TRACKING_URL,
    trackingCode: String? = FAKE_TRACKING_CODE_PRE_TRANSIT,
    carrier: ShipmentTrackingCarrier = ShipmentTrackingCarrier.FEDEX,
    vendor: ShipmentTrackingVendor = ShipmentTrackingVendor.EASY_POST,
    trackedStatuses: Set<Shipment.TrackingStatus> = setOf(trackingStatus),
    lastTrackingUpdate: DateTime? = clock.currentDateTime(),
    vendorTrackerId: String? = null,
    vendorShipmentId: String? = null,
): ShipmentTrackerEvent {
    val shipmentTrackerEvent = createEvent(SHIPMENT_TRACKER_EVENTS, token) {
        ShipmentTrackerEvent(
            token = shipmentToken,
            version = version,
            trackingStatus = trackingStatus,
            shipmentTrackerToken = token,
            trackingUrl = trackingUrl,
            trackingCode = trackingCode,
            carrier = carrier,
            vendor = vendor,
            trackedStatuses = trackedStatuses,
            lastTrackingUpdate = lastTrackingUpdate,
            vendorTrackerId = vendorTrackerId,
            vendorShipmentId = vendorShipmentId,
        )
    }
    refreshMostValidShipmentTracker(shipmentToken)
    return shipmentTrackerEvent
}

fun ServiceEventFixture.singleShipmentTrackerOrNull(token: Token<SHIPMENT_TRACKER>): ShipmentTrackerEvent? =
    getEventOrNull(SHIPMENT_TRACKER_EVENTS, token)

fun ServiceEventFixture.shipmentTrackerForShipmentOrNull(shipmentToken: Token<SHIPMENT>): ShipmentTrackerEvent? =
    getShipmentTrackerEvents().lastOrNull { it.token == shipmentToken }

fun ServiceEventFixture.shipmentTrackerByVendorTrackerIdOrNull(vendorTrackerId: String): ShipmentTrackerEvent? =
    getShipmentTrackerEvents().lastOrNull { it.vendorTrackerId == vendorTrackerId }

fun ServiceEventFixture.shipmentTrackerByTrackingCodeOrNull(trackingCode: String): ShipmentTrackerEvent? =
    getShipmentTrackerEvents().lastOrNull { it.trackingCode == trackingCode }

fun ServiceEventFixture.getShipmentTrackerEvents(): Collection<ShipmentTrackerEvent> =
    getEvents(SHIPMENT_TRACKER_EVENTS)

/**
 * Update the stored [ShipmentTrackerEvent] for [shipmentTrackerToken] via [eventModifier], then
 * republish. Mirrors the replication path: a service-side write to a shipment tracker publishes a
 * new `ShipmentTrackerEvent`, and downstream consumers see the modified event.
 */
fun ServiceEventFixture.updateShipmentTracker(
    shipmentTrackerToken: Token<SHIPMENT_TRACKER>,
    eventModifier: (event: ShipmentTrackerEvent) -> ShipmentTrackerEvent,
): ShipmentTrackerEvent {
    val shipmentTrackerEvent = updateEvent(SHIPMENT_TRACKER_EVENTS, shipmentTrackerToken, eventModifier)
    refreshMostValidShipmentTracker(shipmentTrackerEvent.token)
    return shipmentTrackerEvent
}

/**
 * Update the most-recent stored [ShipmentTrackerEvent] for [shipmentToken] via [eventModifier],
 * then republish. Convenience wrapper for tests that key off the shipment token rather than the
 * tracker row token. No-op if no tracker has been recorded for the shipment.
 */
fun ServiceEventFixture.updateShipmentTrackerForShipment(
    shipmentToken: Token<SHIPMENT>,
    eventModifier: (event: ShipmentTrackerEvent) -> ShipmentTrackerEvent,
): ShipmentTrackerEvent? {
    val trackerToken = getShipmentTrackerEvents()
        .lastOrNull { it.token == shipmentToken }
        ?.shipmentTrackerToken
        ?: return null
    return updateShipmentTracker(trackerToken, eventModifier)
}

fun ServiceEventFixture.createShipmentIssue(
    shipmentToken: Token<SHIPMENT>,
    issueType: ShipmentIssueType = ShipmentIssueType.DUTIES_PAYMENT_REQUESTED,
    detectedAt: DateTime = clock.currentDateTime(),
    dismissedAt: DateTime? = null,
    token: Token<SHIPMENT_ISSUE> = tokenGenerator.generateToken(SHIPMENT_ISSUE),
    version: Long = 1L,
): ShipmentIssueEvent = createEvent(SHIPMENT_ISSUE_EVENTS, token) {
    ShipmentIssueEvent(
        token = token,
        version = version,
        shipmentToken = shipmentToken,
        issueType = issueType,
        detectedAt = detectedAt,
        dismissedAt = dismissedAt,
    )
}

fun ServiceEventFixture.singleShipmentIssueOrNull(token: Token<SHIPMENT_ISSUE>): ShipmentIssueEvent? =
    getEventOrNull(SHIPMENT_ISSUE_EVENTS, token)

private fun EasyPostTracker.toShipmentTrackingCarrier(
    fallbackProvider: ShipmentCarrier?,
): ShipmentTrackingCarrier =
    ShipmentCarrier.fromEasyPostString(carrier)?.toShipmentTrackingCarrier()
        ?: fallbackProvider?.toShipmentTrackingCarrier()
        ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN

private fun EasyPostTracker.trackedStatuses(
    trackingStatus: Shipment.TrackingStatus,
): Set<Shipment.TrackingStatus> =
    tracking_details
        .mapNotNullTo(mutableSetOf()) { it.status?.toShipmentTrackingStatus() }
        .apply { add(trackingStatus) }

private fun EasyPostTracker.Status.toShipmentTrackingStatus(): Shipment.TrackingStatus =
    when (this) {
        EasyPostTracker.Status.unknown -> Shipment.TrackingStatus.UNKNOWN
        EasyPostTracker.Status.pre_transit -> Shipment.TrackingStatus.PRE_TRANSIT
        EasyPostTracker.Status.in_transit -> Shipment.TrackingStatus.IN_TRANSIT
        EasyPostTracker.Status.out_for_delivery -> Shipment.TrackingStatus.OUT_FOR_DELIVERY
        EasyPostTracker.Status.delivered -> Shipment.TrackingStatus.DELIVERED
        EasyPostTracker.Status.available_for_pickup -> Shipment.TrackingStatus.AVAILABLE_FOR_PICKUP
        EasyPostTracker.Status.return_to_sender -> Shipment.TrackingStatus.RETURN_TO_SENDER
        EasyPostTracker.Status.failure -> Shipment.TrackingStatus.FAILURE
        EasyPostTracker.Status.cancelled -> Shipment.TrackingStatus.CANCELLED
        EasyPostTracker.Status.error -> Shipment.TrackingStatus.ERROR
    }

fun ServiceEventFixture.getShipmentIssueEvents(): Collection<ShipmentIssueEvent> =
    getEvents(SHIPMENT_ISSUE_EVENTS)

/**
 * Update the stored [ShipmentIssueEvent] for [token] via [eventModifier], then republish, mirroring
 * a service-side write to the issue (e.g. dismissal) that publishes a new `ShipmentIssueEvent`.
 */
fun ServiceEventFixture.updateShipmentIssue(
    token: Token<SHIPMENT_ISSUE>,
    eventModifier: (event: ShipmentIssueEvent) -> ShipmentIssueEvent,
): ShipmentIssueEvent = updateEvent(SHIPMENT_ISSUE_EVENTS, token, eventModifier)
