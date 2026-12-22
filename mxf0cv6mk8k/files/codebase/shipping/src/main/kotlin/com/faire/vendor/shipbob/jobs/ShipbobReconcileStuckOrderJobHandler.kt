package com.faire.vendor.shipbob.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.fulfillment.staging_simulation.admin.SimulateFulfillmentShipmentAdminAction
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.settings.FulfillmentSetting.SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS
import com.faire.settings.Settings
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobBrandOrderShipmentGate
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.CreateResult
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentMapper
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderReconciliationResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderReconciliationResolver.ReconciliationDecision
import com.faire.shipping.fulfillment.service.shipbob.ShipbobOrderResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostCalculator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostFetcher
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCreationContextLoader
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentTrackingSyncChecker
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSourceOrder
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobReconcileStuckOrderJobHandler @Inject constructor(
    private val shipbobFulfillmentShipmentCreator: ShipbobFulfillmentShipmentCreator,
    private val shipbobOrderResolver: ShipbobOrderResolver,
    private val shipbobShipmentCostFetcher: ShipbobShipmentCostFetcher,
    private val shipbobShipmentTrackingSyncChecker: ShipbobShipmentTrackingSyncChecker,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val jobLocker: JobLocker,
    private val env: Env,
) : JobHandler<ShipbobReconcileStuckOrderJob> {

    override fun handle(job: ShipbobReconcileStuckOrderJob): JobRun {
        val fulfillmentOrderToken = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, job.fulfillmentRequestToken)?.fulfillmentOrderToken
        } ?: error("No fulfillment order found for fulfillment request ${job.fulfillmentRequestToken.id}")

        val context = loadContext(job)
            ?: return JobRun.skip(
                "Fulfillment request ${job.fulfillmentRequestToken.id} references a fulfillment order; " +
                    "batched stuck-order reconciliation is not supported",
            )

        if (
            context.pushStatus != PushStatus.PUSHED ||
            context.fulfillmentStatus !in listOf(FulfillmentStatus.PROCESSING, FulfillmentStatus.VENDOR_EXCEPTION)
        ) {
            return JobRun.skip(
                "Fulfillment request ${job.fulfillmentRequestToken.id} is no longer a reconciliation candidate " +
                    "(pushStatus: ${context.pushStatus}, fulfillmentStatus: ${context.fulfillmentStatus})",
            )
        }
        if (ShipbobBrandOrderShipmentGate.shouldRefuseShipmentCreation(context.brandOrderState)) {
            return JobRun.skip(
                "Brand order ${context.brandOrderToken.id} is already ${context.brandOrderState}; " +
                    "refusing to create additional ShipBob shipments",
            )
        }
        val storedExternalOrderId = context.externalOrderId
            ?: error("Fulfillment request ${job.fulfillmentRequestToken.id} is PUSHED but has no external order id")
        // Staging simulation marks requests pushed without creating a ShipBob order, so there is nothing to fetch.
        if (
            !env.isProduction &&
            storedExternalOrderId.startsWith(SimulateFulfillmentShipmentAdminAction.SIMULATED_EXTERNAL_ORDER_ID_PREFIX)
        ) {
            return JobRun.skip("ShipBob order $storedExternalOrderId was simulated and does not exist in ShipBob")
        }

        if (!shipbobShipmentTrackingSyncChecker.isEnabled(context.brandToken)) {
            return JobRun.skip("SHIPMENT_TRACKING_SYNC not enabled for brand ${context.brandToken.id}")
        }

        val resolution = shipbobOrderResolver.resolveOrder(
            credentialContext = BrandAccount(context.brandToken),
            fulfillmentRequestToken = job.fulfillmentRequestToken,
            storedExternalOrderId = storedExternalOrderId,
        )
        val shipbobOrder = when (resolution) {
            is ShipbobOrderResolver.Result.Found -> resolution.order
            ShipbobOrderResolver.Result.NotFound -> return skipOrCancelMissingShipbobOrder(job, context, storedExternalOrderId)
            is ShipbobOrderResolver.Result.MultipleLiveOrders -> return JobRun.skip(
                "ShipBob has no order $storedExternalOrderId but multiple live orders for ${job.fulfillmentRequestToken.id}: " +
                    "${resolution.orderIds.joinToString(",")}; not canceling",
            )
        }
        val externalOrderId = shipbobOrder.id.toString()

        val shipments = when (val decision = ShipbobOrderReconciliationResolver.resolve(shipbobOrder)) {
            is ReconciliationDecision.Abandon -> {
                markFulfillmentRequestCanceled(job)
                return JobRun.skip(decision.reason)
            }
            is ReconciliationDecision.VendorException -> {
                updateFulfillmentRequest(job) { markVendorExceptionIfProcessing() }
                return JobRun.skip(decision.reason)
            }
            is ReconciliationDecision.Skip -> {
                resumeProcessingIfShipbobResumed(job, shipbobOrder)
                return JobRun.skip(decision.reason)
            }
            is ReconciliationDecision.CreateShipments -> {
                resumeProcessingIfShipbobResumed(job, shipbobOrder)
                decision.shipments
            }
        }

        val missingShipments = shipments.filter { shipment ->
            shipment.id.toString() !in context.existingExternalShipmentIds
        }
        if (missingShipments.isEmpty()) {
            return JobRun.skip(
                "Fulfillment request ${job.fulfillmentRequestToken.id} already has all ShipBob shipments",
            )
        }

        val shipmentCosts = shipbobShipmentCostFetcher.fetchAvailableShipmentCosts(missingShipments.map { it.id })
        val shipmentIdsMissingCosts = missingShipments.map { it.id }.filter { it !in shipmentCosts }
        if (shipmentIdsMissingCosts.isNotEmpty()) {
            return JobRun.skip(
                "Billing data not yet available for shipments $shipmentIdsMissingCosts " +
                    "of ShipBob order $externalOrderId",
            )
        }

        logger.info(
            "Reconciling stuck ShipBob order",
            mapOf(
                "fulfillmentRequestToken" to job.fulfillmentRequestToken.id,
                "shipbobOrderId" to externalOrderId,
                "missingShipmentCount" to missingShipments.size.toString(),
            ),
        )

        val shipmentsToCreate = missingShipments.mapNotNull { shipment ->
            val productIdentifiers = ShipbobFulfillmentShipmentMapper.toProductIdentifiers(shipment)
            if (productIdentifiers.isEmpty()) {
                logger.warn(
                    "Skipping shipment with no linkable products",
                    mapOf(
                        "shipmentId" to shipment.id.toString(),
                        "totalProducts" to shipment.products.size.toString(),
                    ),
                )
                return@mapNotNull null
            }

            ShipbobFulfillmentShipmentMapper.toFulfillmentShipment(
                shipment = shipment,
                productIdentifiers = productIdentifiers,
                fulfillmentPrice = ShipbobShipmentCostCalculator.billedAmount(
                    cost = shipmentCosts.getValue(shipment.id),
                    sourceOrder = ShipbobSourceOrder.BrandOrder(context.brandToken),
                    estimateResidentialSurcharge = context.estimateResidentialSurcharge,
                    carrier = shipment.tracking?.carrier,
                    carrierService = shipment.tracking?.carrierService,
                ),
            )
        }
        if (shipmentsToCreate.isEmpty()) {
            return JobRun.skip(
                "ShipBob order $externalOrderId has no shipments with linkable products to reconcile",
            )
        }

        return jobLocker.getLockAndDoWork(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(job.fulfillmentRequestToken),
            handleNotAcquired = {
                JobRun.tryLater(
                    message = "ShipBob shipment create lock held for ${job.fulfillmentRequestToken.id}",
                )
            },
        ) {
            when (
                val result = shipbobFulfillmentShipmentCreator.createRemainingShipments(
                    fulfillmentRequestToken = job.fulfillmentRequestToken,
                    fulfillmentOrderToken = fulfillmentOrderToken,
                    shipmentsToCreate = shipmentsToCreate,
                )
            ) {
                is CreateResult.Created -> JobRun.done()
                is CreateResult.Skipped -> JobRun.skip(result.reason)
            }
        }
    }

    private fun loadContext(job: ShipbobReconcileStuckOrderJob): ReconciliationContext? {
        return transactor.callReplicaReadOnly { session ->
            val request = FulfillmentRequestQueries.findByToken(session, job.fulfillmentRequestToken)
            if (FulfillmentRequestSourceResolver.isFulfillmentOrderReference(request.sourceOrderReferenceId)) {
                return@callReplicaReadOnly null
            }
            val brandOrderToken = request.sourceOrderReferenceId?.toToken<BRAND_ORDER>()
                ?: error("No brand order token found for fulfillment request ${job.fulfillmentRequestToken.id}")
            val brandOrder = ShippingBrandOrderViewQueries.findByToken(session, brandOrderToken)
            ReconciliationContext(
                pushStatus = request.pushStatus,
                fulfillmentStatus = request.fulfillmentStatus,
                externalOrderId = request.externalOrderId,
                brandToken = brandOrder.brandToken,
                brandOrderToken = brandOrderToken,
                brandOrderState = brandOrder.state,
                pushedAt = request.pushedAt,
                existingExternalShipmentIds = FulfillmentShipmentQueries
                    .findLinkedByFulfillmentRequestToken(session, job.fulfillmentRequestToken)
                    .mapNotNullTo(mutableSetOf()) { it.externalShipmentId },
                estimateResidentialSurcharge = ShipbobShipmentCreationContextLoader
                    .hasResidentialShippingAddress(session, request),
            )
        }
    }

    private fun skipOrCancelMissingShipbobOrder(
        job: ShipbobReconcileStuckOrderJob,
        context: ReconciliationContext,
        externalOrderId: String,
    ): JobRun {
        val minimumAge = Duration.standardHours(settings.get(SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS).toLong())
        val pushedBefore = clock.currentDateTime().minus(minimumAge)
        val pushedAt = context.pushedAt
        if (pushedAt == null || pushedAt.isAfter(pushedBefore)) {
            logger.warn(
                "ShipBob order not found for a fulfillment request inside the minimum age; not canceling",
                mapOf(
                    "fulfillmentRequestToken" to job.fulfillmentRequestToken.id,
                    "shipbobOrderId" to externalOrderId,
                ),
            )
            return JobRun.skip("ShipBob order $externalOrderId does not exist in ShipBob yet")
        }
        markFulfillmentRequestCanceled(job)
        return JobRun.skip("ShipBob order $externalOrderId does not exist in ShipBob")
    }

    private fun resumeProcessingIfShipbobResumed(
        job: ShipbobReconcileStuckOrderJob,
        shipbobOrder: ShipbobGetOrderResponse,
    ) {
        if (ShipbobOrderReconciliationResolver.reportsActiveFulfillment(shipbobOrder)) {
            updateFulfillmentRequest(job) { markProcessingIfVendorException() }
        }
    }

    private fun markFulfillmentRequestCanceled(job: ShipbobReconcileStuckOrderJob) {
        updateFulfillmentRequest(job) { markCanceled() }
        logger.info(
            "Marked fulfillment request canceled after terminal ShipBob order state",
            mapOf("fulfillmentRequestToken" to job.fulfillmentRequestToken.id),
        )
    }

    private fun updateFulfillmentRequest(
        job: ShipbobReconcileStuckOrderJob,
        update: DbFulfillmentRequest.() -> Unit,
    ) {
        transactor.callPrimary { session ->
            FulfillmentRequestQueries.findByTokenForUpdate(session, job.fulfillmentRequestToken).update()
        }
    }

    private data class ReconciliationContext(
        val pushStatus: PushStatus,
        val fulfillmentStatus: FulfillmentStatus,
        val externalOrderId: String?,
        val brandToken: Token<BRAND>,
        val brandOrderToken: Token<BRAND_ORDER>,
        val brandOrderState: BrandOrder.State,
        val pushedAt: DateTime?,
        val existingExternalShipmentIds: Set<String>,
        val estimateResidentialSurcharge: Boolean,
    )
}
