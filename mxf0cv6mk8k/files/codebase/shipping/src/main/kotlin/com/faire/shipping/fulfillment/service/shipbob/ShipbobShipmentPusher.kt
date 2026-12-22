package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentShipmentPushExclusionReason
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.RefusalType
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.ShipmentOutcome
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostResolver.Resolution
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.PushOutcome
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.NewBox
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.PendingDelivery
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.SavedBox
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.SavedBoxes
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipment
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.eclipse.jetty.http.HttpStatus
import org.joda.time.DateTime
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private val RETRY_WINDOW: Duration = Duration.standardDays(15)

/**
 * How long a saved box may be missing from its ShipBob order before the push excludes it. ShipBob can send the
 * order.shipped webhook for a new shipment before its order API lists that shipment, so a box saved from the webhook
 * can be missing from the order the push reads right after.
 */
private val UNLISTED_BOX_GRACE: Duration = Duration.standardHours(6)

/**
 * How long to wait before retrying boxes the backend refuses as updates to an existing FBF shipment. A push whose
 * backend call timed out leaves its create running, and a retry that arrives before that create commits reads as an
 * update. Once it commits, the backend returns the existing shipment for the tracking code and the retry links it.
 */
private val UPDATE_REJECTION_RETRY_DELAY: Duration = Duration.standardSeconds(30)

private val RETRYABLE_CLIENT_ERROR_CODES = setOf(
    HttpStatus.REQUEST_TIMEOUT_408,
    HttpStatus.CONFLICT_409,
    HttpStatus.TOO_MANY_REQUESTS_429,
)

private val ShipbobShipment.isLabeled: Boolean
    get() = tracking?.trackingNumber != null && tracking?.carrier != null

private val ShipbobShipment.isReadyToCreate: Boolean
    get() = isLabeled && status != ShipbobShipmentStatus.ON_HOLD

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPusher @Inject constructor(
    private val shipbobShipmentPushStore: ShipbobShipmentPushStore,
    private val shipbobShipmentCreationContextLoader: ShipbobShipmentCreationContextLoader,
    private val shipbobShipmentTrackingSyncChecker: ShipbobShipmentTrackingSyncChecker,
    private val shipbobShipmentCostFetcher: ShipbobShipmentCostFetcher,
    private val shipbobOrderResolver: ShipbobOrderResolver,
    private val shipbobFulfillmentShipmentCreator: ShipbobFulfillmentShipmentCreator,
    private val jobLocker: JobLocker,
    private val fulfillmentShipmentEventsService: FulfillmentShipmentEventsService,
    private val clock: Clock,
) {

    private data class PushRequest(
        val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        val context: ShipbobShipmentCreationContext,
    ) {
        val logDetails: Map<String, String>
            get() = mapOf(
                "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                "shipbobOrderId" to context.externalOrderId.orEmpty(),
            )

        fun withExternalOrderId(externalOrderId: String): PushRequest {
            return copy(context = context.copy(externalOrderId = externalOrderId))
        }
    }

    fun push(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): JobRun {
        return jobLocker.getLockAndDoWork(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken),
            handleNotAcquired = {
                JobRun.tryLater(message = "ShipBob shipment create lock held for ${fulfillmentRequestToken.id}")
            },
        ) {
            try {
                pushInsideLock(fulfillmentRequestToken, fulfillmentOrderToken)
            } catch (e: ShipbobUnreadableOrderException) {
                // Retrying gets the same body back, so don't spend the job queue's retries on it. The sweeper
                // republishes the job every 15 minutes, so the boxes push on their own once the response reads.
                logger.error(
                    e,
                    "Couldn't read the ShipBob order for a push, not retrying until the next sweep",
                    mapOf(
                        "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                        "shipbobOrderId" to e.externalOrderId,
                    ),
                )
                ShipbobShipmentPushMetrics.recordRun(PushOutcome.UNREADABLE_VENDOR_ORDER)
                // Skip rather than abort: the error log and outcome metric above are the alert, and an ABORTED run would
                // log a second error every sweep.
                JobRun.skip("Couldn't read ShipBob order ${e.externalOrderId} for ${fulfillmentRequestToken.id}")
            } finally {
                forwardPendingDeliveries(fulfillmentRequestToken)
            }
        }
    }

    private fun billedCosts(request: PushRequest, boxes: List<SavedBox>): Map<String, ShipbobShipmentCost> {
        val billingByExternalShipmentId = shipbobShipmentCostFetcher.fetchShipmentBilling(
            boxes.map { it.externalShipmentId.toLong() },
        ).mapKeys { it.key.toString() }
        val unusableReasonsByExternalShipmentId = billingByExternalShipmentId.mapNotNull { (externalShipmentId, billing) ->
            (billing as? Resolution.Unusable)?.let { externalShipmentId to it.reason }
        }.toMap()
        if (unusableReasonsByExternalShipmentId.isNotEmpty()) {
            logger.warn(
                "ShipBob billing for saved boxes doesn't add up, treating them as unbilled",
                request.logDetails + mapOf(
                    "externalShipmentIds" to unusableReasonsByExternalShipmentId.keys.joinToString(","),
                    "reasons" to unusableReasonsByExternalShipmentId.values.joinToString(","),
                ),
            )
        }
        return boxes.mapNotNull { box ->
            (billingByExternalShipmentId[box.externalShipmentId] as? Resolution.Billed)?.let {
                box.externalShipmentId to it.cost
            }
        }.toMap()
    }

    private fun pushInsideLock(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): JobRun {
        val loadedBoxes = shipbobShipmentPushStore.loadBoxes(fulfillmentRequestToken)
        if (loadedBoxes.pushable.isEmpty()) {
            return finish(PushOutcome.NOTHING_TO_PUSH, "No ShipBob boxes waiting for ${fulfillmentRequestToken.id}")
        }
        return try {
            pushLoadedBoxes(fulfillmentRequestToken, fulfillmentOrderToken, loadedBoxes)
        } catch (e: Exception) {
            runCatching { expireFailingBoxes(fulfillmentRequestToken) }
                .onFailure { e.addSuppressed(it) }
            throw e
        }
    }

    private fun pushLoadedBoxes(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        loadedBoxes: SavedBoxes,
    ): JobRun {
        val pushableBoxes = loadedBoxes.pushable
        val loadedRequest = PushRequest(
            fulfillmentRequestToken = fulfillmentRequestToken,
            fulfillmentOrderToken = fulfillmentOrderToken,
            context = shipbobShipmentCreationContextLoader.load(fulfillmentRequestToken),
        )

        val sourceOrder = loadedRequest.context.sourceOrder
        if (
            sourceOrder is ShipbobSourceOrder.BrandOrder &&
            !shipbobShipmentTrackingSyncChecker.isEnabled(sourceOrder.brandToken)
        ) {
            exclude(loadedRequest, pushableBoxes, FulfillmentShipmentPushExclusionReason.TRACKING_SYNC_DISABLED)
            return finish(
                PushOutcome.EXCLUDED,
                "SHIPMENT_TRACKING_SYNC not enabled for brand ${sourceOrder.brandToken.id}",
            )
        }

        val storedExternalOrderId = loadedRequest.context.externalOrderId
        if (storedExternalOrderId == null) {
            exclude(loadedRequest, pushableBoxes, FulfillmentShipmentPushExclusionReason.MISSING_VENDOR_ORDER_ID)
            return finish(PushOutcome.EXCLUDED, "Fulfillment request ${fulfillmentRequestToken.id} has no ShipBob order id")
        }
        val resolution = shipbobOrderResolver.resolveOrder(
            credentialContext = loadedRequest.context.credentialContext,
            fulfillmentRequestToken = fulfillmentRequestToken,
            storedExternalOrderId = storedExternalOrderId,
        )
        val order = when (resolution) {
            is ShipbobOrderResolver.Result.Found -> resolution.order
            ShipbobOrderResolver.Result.NotFound -> error("ShipBob has no order $storedExternalOrderId for ${fulfillmentRequestToken.id}")
            is ShipbobOrderResolver.Result.MultipleLiveOrders -> error(
                "ShipBob has no order $storedExternalOrderId but multiple live orders for ${fulfillmentRequestToken.id}: " +
                    resolution.orderIds.joinToString(","),
            )
        }
        val externalOrderId = order.id.toString()
        val request = loadedRequest.withExternalOrderId(externalOrderId)
        if (order.status == ShipbobOrderStatus.CANCELLED) {
            exclude(request, pushableBoxes, FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR)
            return finish(PushOutcome.EXCLUDED, "ShipBob order $externalOrderId is cancelled")
        }

        val shipmentsById = order.shipments.orEmpty().associateBy { it.id.toString() }
        val (unlistedBoxes, listedBoxes) = pushableBoxes.partition { it.externalShipmentId !in shipmentsById }
        val (recentlyUnlistedBoxes, longUnlistedBoxes) = unlistedBoxes.partition { isWithinUnlistedGrace(it.createdAt) }
        exclude(request, longUnlistedBoxes, FulfillmentShipmentPushExclusionReason.MISSING_FROM_VENDOR_ORDER)
        val boxesByExclusionReason = listedBoxes.groupBy { box ->
            vendorExclusionReasonOrNull(shipmentsById.getValue(box.externalShipmentId))
        }
        for ((reason, boxes) in boxesByExclusionReason) {
            if (reason != null) {
                exclude(request, boxes, reason)
            }
        }
        val creatableBoxes = boxesByExclusionReason[null].orEmpty()

        val newBoxes = shipmentsById.values
            .filter { shipment ->
                shipment.id.toString() !in loadedBoxes.knownExternalShipmentIds &&
                    vendorExclusionReasonOrNull(shipment) == null &&
                    shipment.isLabeled
            }
            .map { NewBox(it.id.toString(), it.tracking?.trackingNumber, it.tracking?.carrier) }
        if (newBoxes.isNotEmpty()) {
            val newlySaved = shipbobShipmentPushStore.saveNewBoxes(request.fulfillmentRequestToken, newBoxes)
            if (newlySaved.isNotEmpty()) {
                logger.info(
                    "Saved ShipBob boxes found on the order, waiting for their billing",
                    request.logDetails + ("externalShipmentIds" to newlySaved.joinToString(",") { it.externalShipmentId }),
                )
                return finish(
                    PushOutcome.SAVED_NEW_BOXES,
                    "Saved ${newlySaved.size} new ShipBob boxes for $externalOrderId",
                )
            }
        }
        if (creatableBoxes.isEmpty()) {
            if (recentlyUnlistedBoxes.isNotEmpty()) {
                return finish(
                    PushOutcome.WAITING_FOR_SHIPBOB,
                    "ShipBob order $externalOrderId does not list boxes " +
                        "${recentlyUnlistedBoxes.joinToString(",") { it.externalShipmentId }} yet",
                )
            }
            return finish(PushOutcome.EXCLUDED, "No ShipBob boxes left to create for $externalOrderId")
        }
        val readyBoxes = creatableBoxes.filter { shipmentsById.getValue(it.externalShipmentId).isReadyToCreate }
        if (readyBoxes.isEmpty()) {
            return waitOrExpire(
                request,
                creatableBoxes,
                PushOutcome.WAITING_FOR_SHIPBOB,
                "ShipBob has not labeled or released the boxes of $externalOrderId",
            )
        }

        val costsByExternalShipmentId = billedCosts(request, readyBoxes)
        val unbilledBoxes = readyBoxes.filter { it.externalShipmentId !in costsByExternalShipmentId }
        if (unbilledBoxes.isNotEmpty()) {
            return waitOrExpire(
                request,
                unbilledBoxes,
                PushOutcome.WAITING_FOR_BILLING,
                "Waiting for billing on ${request.fulfillmentRequestToken.id}",
            )
        }

        return createBoxes(request, readyBoxes, loadedBoxes.hasLinkedBox, shipmentsById, costsByExternalShipmentId)
    }

    private fun createBoxes(
        request: PushRequest,
        creatableBoxes: List<SavedBox>,
        hasLinkedBox: Boolean,
        shipmentsById: Map<String, ShipbobShipment>,
        costsByExternalShipmentId: Map<String, ShipbobShipmentCost>,
    ): JobRun {
        val productIdentifiersByBox = creatableBoxes.associateWith { box ->
            ShipbobFulfillmentShipmentMapper.toProductIdentifiers(shipmentsById.getValue(box.externalShipmentId))
        }
        val (unlinkable, linkable) = productIdentifiersByBox.entries.partition { it.value.isEmpty() }
        exclude(request, unlinkable.map { it.key }, FulfillmentShipmentPushExclusionReason.NO_LINKABLE_PRODUCTS)
        if (linkable.isEmpty()) {
            return finish(
                PushOutcome.EXCLUDED,
                "No ShipBob boxes with linkable products for ${request.fulfillmentRequestToken.id}",
            )
        }

        val shipmentsToCreate = linkable.map { (box, productIdentifiers) ->
            val shipment = shipmentsById.getValue(box.externalShipmentId)
            ShipbobFulfillmentShipmentMapper.toFulfillmentShipment(
                shipment = shipment,
                productIdentifiers = productIdentifiers,
                fulfillmentPrice = ShipbobShipmentCostCalculator.billedAmount(
                    cost = costsByExternalShipmentId.getValue(box.externalShipmentId),
                    sourceOrder = request.context.sourceOrder,
                    estimateResidentialSurcharge = request.context.estimateResidentialSurcharge,
                    carrier = shipment.tracking?.carrier,
                    carrierService = shipment.tracking?.carrierService,
                ),
            )
        }
        val outcomesByExternalShipmentId = retryUpdateRejections(
            request = request,
            shipmentsToCreate = shipmentsToCreate,
            outcomesByExternalShipmentId = shipbobFulfillmentShipmentCreator.createShipments(
                fulfillmentRequestToken = request.fulfillmentRequestToken,
                fulfillmentOrderToken = request.fulfillmentOrderToken,
                shipmentsToCreate = shipmentsToCreate,
            ),
        )
        val anyBoxLinked = outcomesByExternalShipmentId.values.any { it is ShipmentOutcome.Linked }
        val boxesByRefusalType = linkable.map { it.key }.groupBy { box ->
            (outcomesByExternalShipmentId[box.externalShipmentId] as? ShipmentOutcome.Refused)?.type
        }
        for ((type, boxes) in boxesByRefusalType) {
            if (type != null) {
                exclude(request, boxes, refusalExclusionReason(type, hasLinkedSibling = hasLinkedBox || anyBoxLinked))
            }
        }
        if (!anyBoxLinked && outcomesByExternalShipmentId.values.any { it is ShipmentOutcome.Refused }) {
            return finish(PushOutcome.EXCLUDED, "Backend refused ShipBob boxes for ${request.fulfillmentRequestToken.id}")
        }
        return finish(PushOutcome.CREATED, "Created ShipBob boxes for ${request.fulfillmentRequestToken.id}")
    }

    private fun retryUpdateRejections(
        request: PushRequest,
        shipmentsToCreate: List<ShippedFulfillmentShipment>,
        outcomesByExternalShipmentId: Map<String, ShipmentOutcome>,
    ): Map<String, ShipmentOutcome> {
        val rejectedExternalShipmentIds = outcomesByExternalShipmentId
            .filterValues { (it as? ShipmentOutcome.Refused)?.type == RefusalType.SHIPMENT_UPDATE_REJECTED }
            .keys
        if (rejectedExternalShipmentIds.isEmpty()) {
            return outcomesByExternalShipmentId
        }
        logger.info(
            "Retrying ShipBob boxes the backend refused as updates to existing FBF shipments",
            request.logDetails + ("externalShipmentIds" to rejectedExternalShipmentIds.joinToString(",")),
        )
        clock.sleepInterruptibly(UPDATE_REJECTION_RETRY_DELAY)
        return outcomesByExternalShipmentId + shipbobFulfillmentShipmentCreator.createShipments(
            fulfillmentRequestToken = request.fulfillmentRequestToken,
            fulfillmentOrderToken = request.fulfillmentOrderToken,
            shipmentsToCreate = shipmentsToCreate.filter { it.externalShipmentId in rejectedExternalShipmentIds },
        )
    }

    private fun forwardPendingDeliveries(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>) {
        val pendingDeliveries = try {
            shipbobShipmentPushStore.findPendingDeliveries(fulfillmentRequestToken)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Couldn't load the pending deliveries of ShipBob boxes",
                mapOf("fulfillmentRequestToken" to fulfillmentRequestToken.id),
            )
            return
        }
        for (pendingDelivery in pendingDeliveries) {
            forwardPendingDelivery(fulfillmentRequestToken, pendingDelivery)
        }
    }

    private fun forwardPendingDelivery(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        pendingDelivery: PendingDelivery,
    ) {
        val details = mapOf(
            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
            "fulfillmentShipmentToken" to pendingDelivery.fulfillmentShipmentToken.id,
            "deliveredAt" to pendingDelivery.deliveredAt.toString(),
        )
        val shouldClearPendingDelivery = try {
            fulfillmentShipmentEventsService.advanceToDelivered(
                pendingDelivery.fulfillmentShipmentToken,
                pendingDelivery.deliveredAt,
            )
            true
        } catch (e: Exception) {
            val isRejected = isRejectedByBackend(e)
            val isExpired = isPastRetryWindow(pendingDelivery.deliveredAt)
            val message = when {
                isRejected -> "Backend rejected a ShipBob delivery, dropping it"
                isExpired -> "Couldn't forward a ShipBob delivery within the retry window, dropping it"
                else -> "Couldn't forward a ShipBob delivery, retrying on the next push"
            }
            logger.error(e, message, details)
            isRejected || isExpired
        }
        if (!shouldClearPendingDelivery) {
            return
        }
        try {
            shipbobShipmentPushStore.clearPendingDelivery(pendingDelivery.fulfillmentShipmentToken)
        } catch (e: Exception) {
            logger.warn(e, "Couldn't clear a forwarded ShipBob delivery", details)
        }
    }

    private fun isRejectedByBackend(e: Exception): Boolean {
        val statusCode = (e as? ApiException)?.error?.statusCode ?: return false
        return HttpStatus.isClientError(statusCode) && statusCode !in RETRYABLE_CLIENT_ERROR_CODES
    }

    private fun refusalExclusionReason(
        type: RefusalType,
        hasLinkedSibling: Boolean,
    ): FulfillmentShipmentPushExclusionReason = when (type) {
        RefusalType.BRAND_ORDER_STATE -> if (hasLinkedSibling) {
            FulfillmentShipmentPushExclusionReason.ADDED_AFTER_ORDER_SHIPPED
        } else {
            FulfillmentShipmentPushExclusionReason.BRAND_ORDER_REFUSED
        }
        RefusalType.SHIPMENT_UPDATE_REJECTED -> FulfillmentShipmentPushExclusionReason.SHIPMENT_UPDATE_REJECTED
        RefusalType.TRACKING_CODE_IN_USE -> FulfillmentShipmentPushExclusionReason.TRACKING_CODE_IN_USE
        RefusalType.FULFILLED_OUTSIDE_FBF -> FulfillmentShipmentPushExclusionReason.FULFILLED_OUTSIDE_FBF
    }

    private fun vendorExclusionReasonOrNull(shipment: ShipbobShipment): FulfillmentShipmentPushExclusionReason? = when {
        shipment.status == ShipbobShipmentStatus.CANCELLED -> FulfillmentShipmentPushExclusionReason.CANCELLED_BY_VENDOR
        shipment.status == ShipbobShipmentStatus.EXCEPTION -> FulfillmentShipmentPushExclusionReason.EXCEPTION_AT_VENDOR
        else -> null
    }

    private fun exclude(request: PushRequest, boxes: List<SavedBox>, reason: FulfillmentShipmentPushExclusionReason) {
        exclude(request.logDetails, boxes, reason)
    }

    private fun exclude(
        logDetails: Map<String, String>,
        boxes: List<SavedBox>,
        reason: FulfillmentShipmentPushExclusionReason,
    ) {
        if (boxes.isEmpty()) {
            return
        }
        shipbobShipmentPushStore.exclude(boxes.map { it.fulfillmentShipmentToken }, reason)
        ShipbobShipmentPushMetrics.recordExcluded(reason, boxes.size)
        val details = logDetails + mapOf(
            "reason" to reason.name,
            "externalShipmentIds" to boxes.joinToString(",") { it.externalShipmentId },
        )
        if (reason.alerts) {
            logger.warn("Excluded ShipBob boxes from the push", details)
        } else {
            logger.info("Excluded ShipBob boxes from the push", details)
        }
    }

    private fun waitOrExpire(
        request: PushRequest,
        waitingBoxes: List<SavedBox>,
        outcome: PushOutcome,
        message: String,
    ): JobRun {
        val expiredBoxes = waitingBoxes.filter { isPastRetryWindow(it.createdAt) }
        if (expiredBoxes.isEmpty()) {
            return finish(outcome, message)
        }
        exclude(request, expiredBoxes, FulfillmentShipmentPushExclusionReason.RETRY_WINDOW_EXPIRED)
        val expiredExternalShipmentIds = expiredBoxes.joinToString(",") { it.externalShipmentId }
        return finish(
            PushOutcome.EXCLUDED,
            "Stopped retrying ShipBob boxes $expiredExternalShipmentIds for ${request.fulfillmentRequestToken.id}: $message",
        )
    }

    private fun expireFailingBoxes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>) {
        val expiredBoxes = shipbobShipmentPushStore.loadBoxes(fulfillmentRequestToken)
            .pushable
            .filter { isPastRetryWindow(it.createdAt) }
        exclude(
            logDetails = mapOf("fulfillmentRequestToken" to fulfillmentRequestToken.id),
            boxes = expiredBoxes,
            reason = FulfillmentShipmentPushExclusionReason.RETRY_WINDOW_EXPIRED,
        )
    }

    private fun isWithinUnlistedGrace(savedAt: DateTime): Boolean {
        return savedAt.isAfter(clock.currentDateTime().minus(UNLISTED_BOX_GRACE))
    }

    private fun isPastRetryWindow(startedAt: DateTime): Boolean {
        return !startedAt.isAfter(clock.currentDateTime().minus(RETRY_WINDOW))
    }

    private fun finish(outcome: PushOutcome, message: String): JobRun {
        ShipbobShipmentPushMetrics.recordRun(outcome)
        return JobRun.done(message)
    }
}
