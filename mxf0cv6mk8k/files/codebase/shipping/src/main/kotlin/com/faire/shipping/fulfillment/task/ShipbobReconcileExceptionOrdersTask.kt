package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.shipbob.ShipbobBrandOrderShipmentGate
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderClient
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.Task
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)
private val slowLogger = SlowLogger(logger)
private const val LIST_ORDERS_BATCH_SIZE = 50
private const val UNRECOGNISED_STATUS_LOG_KEY = "shipbob-exception-order-unrecognised-status"
private val EXCEPTION_OR_HOLD_SHIPMENT_STATUSES = setOf(ShipbobShipmentStatus.EXCEPTION, ShipbobShipmentStatus.ON_HOLD)

/**
 * Checks ShipBob in batches of 50 per brand for active VENDOR_EXCEPTION requests and publishes
 * [ShipbobReconcileStuckOrderJob] for any order that is missing, cancelled, or no longer in exception or on hold.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobReconcileExceptionOrdersTask @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val shipbobOrderClient: ShipbobOrderClient,
) : Task {

    override fun doWork() {
        for ((brandToken, requestTokens) in loadActiveExceptionRequestsByBrand()) {
            try {
                publishReconcileJobsForBrand(brandToken, requestTokens)
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Failed to check ShipBob exception orders for brand, retrying next run",
                    mapOf("brandToken" to brandToken.id),
                )
            }
        }
    }

    private fun publishReconcileJobsForBrand(
        brandToken: Token<BRAND>,
        requestTokens: List<Token<FULFILLMENT_REQUEST>>,
    ) {
        for (batch in requestTokens.chunked(LIST_ORDERS_BATCH_SIZE)) {
            val ordersByReferenceId = shipbobOrderClient
                .listOrdersByReferenceIds(BrandAccount(brandToken), batch.map { it.id })
                .associateBy { it.referenceId }
            val reconcileJobs = batch
                .filter { requestToken -> shouldReconcile(requestToken, ordersByReferenceId[requestToken.id]) }
                .map { ShipbobReconcileStuckOrderJob(it) }
            if (reconcileJobs.isNotEmpty()) {
                jobPublisher.publishInBatch(reconcileJobs)
            }
        }
    }

    private fun shouldReconcile(
        requestToken: Token<FULFILLMENT_REQUEST>,
        order: ShipbobGetOrderResponse?,
    ): Boolean {
        if (order == null) {
            return true
        }
        return when (order.status) {
            ShipbobOrderStatus.PROCESSING,
            ShipbobOrderStatus.PARTIALLY_FULFILLED,
            ShipbobOrderStatus.FULFILLED,
            -> !hasShipmentOnHoldOrException(order)
            ShipbobOrderStatus.CANCELLED -> true
            ShipbobOrderStatus.EXCEPTION,
            ShipbobOrderStatus.IMPORT_REVIEW,
            -> false
            null -> {
                slowLogger.warn(
                    key = UNRECOGNISED_STATUS_LOG_KEY,
                    messageSupplier = { "ShipBob order has no recognised status, leaving request in exception" },
                    metadataSupplier = { mapOf("fulfillmentRequestToken" to requestToken.id) },
                )
                false
            }
        }
    }

    private fun hasShipmentOnHoldOrException(order: ShipbobGetOrderResponse): Boolean {
        return order.shipments.orEmpty().any { it.status in EXCEPTION_OR_HOLD_SHIPMENT_STATUSES }
    }

    private fun loadActiveExceptionRequestsByBrand(): Map<Token<BRAND>, List<Token<FULFILLMENT_REQUEST>>> {
        return transactor.callReplicaReadOnly { session -> findActiveExceptionRequestsByBrand(session) }
    }

    private fun findActiveExceptionRequestsByBrand(
        session: ReadSession,
    ): Map<Token<BRAND>, List<Token<FULFILLMENT_REQUEST>>> {
        val requestsWithBrandOrder = FulfillmentRequestQueries.findPushedUnshippedTokensWithSourceOrderReference(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            fulfillmentStatus = FulfillmentStatus.VENDOR_EXCEPTION,
        ).mapNotNull { (requestToken, sourceOrderReference) ->
            sourceOrderReference?.toTokenOrNull<BRAND_ORDER>()?.let { requestToken to it }
        }
        if (requestsWithBrandOrder.isEmpty()) {
            return mapOf()
        }
        val brandTokenByBrandOrderToken = ShippingBrandOrderViewQueries
            .findByTokens(session, requestsWithBrandOrder.mapToSet { it.second })
            .filterNot { ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(it.state) }
            .associate { it.token to it.brandToken }
        return requestsWithBrandOrder
            .mapNotNull { (requestToken, brandOrderToken) ->
                brandTokenByBrandOrderToken[brandOrderToken]?.let { brandToken -> brandToken to requestToken }
            }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    }
}
