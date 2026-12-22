package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest.Fulfillment.TrackingInfo
import com.faire.shipments.ShipmentCarrier
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_PREFERENCE_UNKNOWN
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.converters.FaireToShopifyFulfillmentsConverter
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandShipment
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentConstants.EXCLUDED_FULFILLMENT_STATUSES
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

private val REQUIRED_CAPABILITIES_FOR_FULFILLMENT_SYNC = listOf(
    LinkCapability.FULFILLMENT_ORDER_PULL,
    LinkCapability.FULFILLMENT_ORDER_PUSH,
)

private val FULFILLABLE_FULFILLMENT_ORDER_STATUSES = setOf(
    ShopifyFulfillmentOrderStatus.OPEN.value,
    ShopifyFulfillmentOrderStatus.IN_PROGRESS.value,
)

private val FULFILLMENT_UNFULFILLABLE_STATUS_CLOSED_ERROR =
    "Fulfillment order (\\d+) has an unfulfillable status= closed.".toRegex()

private const val FULFILLMENT_ORDER_IN_UNFULFILLABLE_STATE_ERROR =
    "The fulfillment order is neither in an open nor an in progress state."

private const val FULFILLMENT_ORDER_ALREADY_FULFILLED_ERROR = "Order is already fulfilled"

private const val FULFILLMENT_LINE_ITEMS_BLANK_ERROR = "Line items can't be blank"

/**
 * Pushes Faire shipments to Shopify as fulfillments
 */
@Singleton
internal class ShopifyFulfillmentPushService @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val shopifyClient: ShopifyClient,
) {
    /**
     * Pushes fulfillments to Shopify for the orders specified by their match ids.
     * If no ids are specified, we push fulfillments for all eligible orders (for the brand link)
     */
    fun pushFulfillments(
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>> = listOf(),
        isManualSync: Boolean = false,
    ): List<FulfillmentPushResult> {
        val fulfillmentSyncData = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            if (!dbBrandLink.push_orders && !isManualSync) {
                return@callPrimaryReadOnly FulfillmentSyncData.Invalid("Order sync not enabled")
            }

            // Check fulfillment sync preference - only allow Faire -> Shopify sync if preference allows it
            val (canPushToShopify, isBidirectionalSync) = when (dbBrandLink.fulfillmentSyncPreference) {
                FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION -> true to false
                FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE -> true to true
                FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE -> false to false
                FULFILLMENT_SYNC_OFF -> false to false
                FULFILLMENT_SYNC_PREFERENCE_UNKNOWN -> false to false
            }
            if (!canPushToShopify) {
                return@callPrimaryReadOnly FulfillmentSyncData.Invalid(
                    "Fulfillment sync preference does not allow Faire -> Shopify sync",
                )
            }

            val dbPosLink = dbBrandLink.pos_link
            if (!dbPosLink.getAbilities().containsAll(REQUIRED_CAPABILITIES_FOR_FULFILLMENT_SYNC)) {
                return@callPrimaryReadOnly FulfillmentSyncData.Invalid("Missing capabilities for fulfillment sync")
            }

            getFulfillmentSyncData(session, isBidirectionalSync, dbPosLink, orderMatchIds, isManualSync)
        }

        when (fulfillmentSyncData) {
            is FulfillmentSyncData.Invalid ->
                return listOf(FulfillmentPushResult.Skip(fulfillmentSyncData.message))
            is FulfillmentSyncData.Valid -> Unit // Data is eligible for sync, so continue executing this function
        }

        return fulfillmentSyncData.orders.map { order ->
            pushFulfillmentsForSingleOrder(
                order = order,
                isManualSync = isManualSync,
            )
        }
    }

    private fun pushFulfillmentsForSingleOrder(
        order: FulfillmentSyncOrderData,
        isManualSync: Boolean,
    ): FulfillmentPushResult {
        val fulfillmentOrders = shopifyClient.getShopifyFulfillmentOrders(
            posCredentials = checkNotNull(brandLinkScoping.posCredentials),
            orderId = order.posOrderExternalId,
        ).fulfillmentOrders

        val fulfillableFulfillmentOrderIds = fulfillmentOrders
            .asSequence()
            .filter { fulfillmentOrder ->
                fulfillmentOrder.status in FULFILLABLE_FULFILLMENT_ORDER_STATUSES
                    && ShopifyFulfillmentOrderSupportedActions.CREATE_FULFILLMENT.value in fulfillmentOrder.supportedActions
            }
            .mapNotNull { it.id }
            .toList()

        val createFulfillmentRequests = FaireToShopifyFulfillmentsConverter.convertShipmentsToFulfillmentRequests(
            shipmentsAsTrackingInfo = order.shipments,
            fulfillmentOrderIds = fulfillableFulfillmentOrderIds,
        )

        if (createFulfillmentRequests.isEmpty()) {
            logger.warn(
                "Did not create fulfillment for order [match ID = ${order.orderMatchId}] because no fulfillment orders " +
                    "were eligible for fulfillment",
            )
            updateFulfillmentSyncState(
                order = order,
                isManualSync = isManualSync,
                newState = SyncState.FULFILLMENT_PERSISTED,
            )
            return FulfillmentPushResult.Success
        }

        var fulfillmentPushFailureCount = 0
        for (createFulfillmentRequest in createFulfillmentRequests) {
            val fulfillmentOrderId = createFulfillmentRequest.lineItemsByFulfillmentOrder
                .single()
                .fulfillmentOrderId
            try {
                val response = shopifyClient.createShopifyFulfillment(
                    posCredentials = checkNotNull(brandLinkScoping.posCredentials),
                    fulfillment = createFulfillmentRequest,
                )
                if (response.fulfillment?.id == null) {
                    return FulfillmentPushResult.Error(
                        "Creating fulfillment failed for pos order: ${order.posOrderExternalId} " +
                            "with fulfillment order $fulfillmentOrderId",
                    )
                }
            } catch (e: ApiFailureException) {
                fulfillmentPushFailureCount++
                // Still catch in case a fulfillment order is closed after our check above
                val isFulfillmentAlreadyExistsError = e.failure.httpCode == 422
                    && e.failure.httpBody?.let { FULFILLMENT_UNFULFILLABLE_STATUS_CLOSED_ERROR.find(it) } != null
                val isFulfillmentOrderInUnfulfillableState = e.failure.httpCode == 422
                    && e.failure.httpBody?.contains(FULFILLMENT_ORDER_IN_UNFULFILLABLE_STATE_ERROR) == true
                val isFulfillmentOrderAlreadyFulfilled = e.failure.httpCode == 422
                    && e.failure.httpBody?.contains(FULFILLMENT_ORDER_ALREADY_FULFILLED_ERROR) == true
                val isFulfillmentLineItemsBlank = e.failure.httpCode == 422
                    && e.failure.httpBody?.contains(FULFILLMENT_LINE_ITEMS_BLANK_ERROR) == true

                when {
                    isFulfillmentAlreadyExistsError -> {
                        logger.warn(
                            "Did not create fulfillment for fulfillment order [id=$fulfillmentOrderId] since the status is closed",
                        )
                    }
                    isFulfillmentOrderInUnfulfillableState -> {
                        logger.warn(
                            "Did not create fulfillment for fulfillment order [id=$fulfillmentOrderId] " +
                                "since the order state is neither open nor in progress",
                        )
                    }
                    isFulfillmentOrderAlreadyFulfilled -> {
                        logger.warn(
                            "Did not create fulfillment for fulfillment order [id=$fulfillmentOrderId] " +
                                "since the order is already fulfilled",
                        )
                    }
                    isFulfillmentLineItemsBlank -> {
                        logger.warn(
                            "Did not create fulfillment for fulfillment order [id=$fulfillmentOrderId] " +
                                "since it has no line items left to fulfill",
                        )
                    }
                    else -> throw e
                }
            }
        }

        val newState = if (fulfillmentPushFailureCount == createFulfillmentRequests.size) {
            SyncState.FULFILLMENT_FAILED
        } else {
            SyncState.FULFILLMENT_PERSISTED
        }
        updateFulfillmentSyncState(order = order, isManualSync = isManualSync, newState = newState)

        return FulfillmentPushResult.Success
    }

    private fun updateFulfillmentSyncState(
        order: FulfillmentSyncOrderData,
        isManualSync: Boolean,
        newState: SyncState,
    ) {
        transactor.callPrimary { session ->
            // We still check for auto push criteria in case another thread running at the same time already
            // changed the match state
            val dbBrandOrderMatch = FaireBrandOrderMatchQueries.findOrderMatchForFulfillmentPush(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                brandOrderMatchId = order.orderMatchId,
                isManualSync = isManualSync,
            ) ?: return@callPrimary

            when (newState) {
                SyncState.FULFILLMENT_PERSISTED -> dbBrandOrderMatch.syncStateManager.fulfillmentPersisted()
                SyncState.FULFILLMENT_FAILED -> dbBrandOrderMatch.syncStateManager.fulfillmentFailed()
                SyncState.START,
                SyncState.NOT_READY_FOR_CREATE,
                SyncState.CANCELLED,
                SyncState.READY_FOR_CREATE,
                SyncState.PRE_SEND,
                SyncState.CREATE_MAYBE_FAILED,
                SyncState.CREATE_FAILED,
                SyncState.CREATE_SUCCEEDED,
                SyncState.CREATE_PERSISTED,
                SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE,
                SyncState.CANCELLATION_FAILED_ON_FAIRE,
                SyncState.CANCELLATION_FAILED_ON_SHOPIFY,
                ->
                    error("Unsupported sync state for fulfillment push: $newState")
            }
            session.update(dbBrandOrderMatch)
        }
    }

    private fun getFulfillmentSyncData(
        session: ReadSession,
        isBidirectionalSync: Boolean,
        dbPosLink: DbPosLink,
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>>,
        isManualSync: Boolean,
    ): FulfillmentSyncData {
        val dbOrderMatches = FaireBrandOrderMatchQueries.findOrderMatchesForFulfillmentPush(
            session = session,
            brandLinkId = brandLinkScoping.brandLinkId,
            orderMatchIds = orderMatchIds,
            isManualSync = isManualSync,
        )
        if (dbOrderMatches.isEmpty()) {
            return FulfillmentSyncData.Invalid("Order match(es) with appropriate criteria not found")
        }

        val orders = dbOrderMatches.mapNotNull { dbOrderMatch ->
            val dbBrandOrder = dbOrderMatch.brand_order
            val dbPosOrder = dbOrderMatch.pos_order!!
            val faireShipments = dbBrandOrder.getShipments(includeDeleted = false).map { it.toShopifyTrackingInfo() }

            // For bidirectional sync, check if shipments differ from existing Shopify fulfillments
            if (isBidirectionalSync) {
                val dbExistingFulfillments = PosOrderFulfillmentQueries.findByPosOrderId(
                    session = session,
                    posLinkId = dbPosLink.id,
                    posOrderId = dbPosOrder.id,
                )
                val shopifyFulfillmentData = dbExistingFulfillments.asSequence()
                    .filter { it.status !in EXCLUDED_FULFILLMENT_STATUSES }
                    .flatMap { dbFulfillment ->
                        dbFulfillment.validTrackingNumbers.map { trackingNumber ->
                            FulfillmentTrackingData(
                                trackingNumber = trackingNumber,
                                trackingCompany = dbFulfillment.trackingCompany,
                            )
                        }
                    }
                    .toList()

                val hasDifferences = hasShipmentDifferences(
                    faireShipments = faireShipments,
                    shopifyFulfillmentData = shopifyFulfillmentData,
                )

                if (!hasDifferences) {
                    logger.info(
                        "Skipping fulfillment push - shipments match existing Shopify fulfillments",
                        metadata = mapOf<String, Any>(
                            "orderMatchId" to dbOrderMatch.id.toString(),
                            "posOrderExternalId" to dbPosOrder.external_id,
                            "shipmentsCount" to faireShipments.size,
                            "fulfillmentsCount" to shopifyFulfillmentData.size,
                        ),
                    )
                    return@mapNotNull null
                }
            }

            FulfillmentSyncOrderData(
                shipments = faireShipments,
                posOrderExternalId = dbPosOrder.external_id,
                orderMatchId = dbOrderMatch.id,
            )
        }

        if (orders.isEmpty()) {
            return FulfillmentSyncData.Invalid(
                "No orders with shipment differences found for fulfillment push",
            )
        }

        return FulfillmentSyncData.Valid(
            posCredentials = dbPosLink.credentialsOrThrow(),
            orders = orders,
        )
    }

    private fun hasShipmentDifferences(
        faireShipments: List<TrackingInfo>,
        shopifyFulfillmentData: List<FulfillmentTrackingData>,
    ): Boolean {
        // Normalize and create sets for comparison
        val faireShipmentSet = faireShipments
            .filter { it.number?.isNotBlank() == true }
            .mapToSet { shipment ->
                val normalizedCarrier = normalizeCarrierForComparison(shipment.company)
                ShipmentComparisonKey(
                    trackingNumber = shipment.number!!.trim(),
                    carrier = normalizedCarrier,
                )
            }

        val shopifyFulfillmentSet = shopifyFulfillmentData
            .filter { it.trackingNumber?.isNotBlank() == true }
            .mapToSet { fulfillment ->
                val normalizedCarrier = normalizeCarrierForComparison(fulfillment.trackingCompany)
                ShipmentComparisonKey(
                    trackingNumber = fulfillment.trackingNumber!!.trim(),
                    carrier = normalizedCarrier,
                )
            }

        // Check if sets are different
        return faireShipmentSet != shopifyFulfillmentSet
    }

    private fun normalizeCarrierForComparison(carrier: String?): String? {
        if (carrier == null) return null

        // Try to parse as ShipmentCarrier enum name (e.g., "USPS", "FEDEX")
        val shipmentCarrier = ShipmentCarrier.carrierFromString(carrier)
        if (shipmentCarrier != null) {
            // Return the enum name in uppercase for consistency
            return shipmentCarrier.name
        }

        // If not a known carrier, return as-is (could be custom carrier name)
        return carrier.trim()
    }

    private data class FulfillmentTrackingData(
        val trackingNumber: String?,
        val trackingCompany: String?,
    )

    private data class ShipmentComparisonKey(
        val trackingNumber: String,
        val carrier: String?,
    )
}

private fun DbFaireBrandShipment.toShopifyTrackingInfo(): TrackingInfo {
    return TrackingInfo(
        number = this.trackingCode,
        company = this.provider,
    )
}

private sealed interface FulfillmentSyncData {
    class Invalid(val message: String) : FulfillmentSyncData
    class Valid(
        val posCredentials: PosCredentials,
        val orders: List<FulfillmentSyncOrderData>,
    ) : FulfillmentSyncData
}

private data class FulfillmentSyncOrderData(
    val shipments: List<TrackingInfo>,
    val posOrderExternalId: String,
    val orderMatchId: Id<DbFaireBrandOrderMatch>,
)

/**
 * Represents the result of the attempted fulfillment push
 */
internal sealed interface FulfillmentPushResult {
    /**
     * There was an error when pushing the fulfillment
     */
    class Error(val message: String) : FulfillmentPushResult

    /**
     * The fulfillment push was skipped because required criteria was not met
     */
    class Skip(val message: String) : FulfillmentPushResult

    /**
     * The fulfillment(s) were successfully pushed to Shopify
     */
    data object Success : FulfillmentPushResult
}
