package com.faire.vendor.shipbob.jobs

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.toTokenOrNull
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentEventJob
import com.faire.shipping.fulfillment.jobs.ShipbobWebhookTopic
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushStore.SavedBoxDelivery
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentEventJobHandler @Inject constructor(
    private val fulfillmentShipmentEventsService: FulfillmentShipmentEventsService,
    private val clock: Clock,
    private val shipbobShipmentPushStore: ShipbobShipmentPushStore,
    @CrdbDefaultCustom private val transactor: Transactor,
) : JobHandler<ShipbobShipmentEventJob> {

    override fun handle(job: ShipbobShipmentEventJob): JobRun {
        when (job.topic) {
            ShipbobWebhookTopic.SHIPMENT_DELIVERED -> {
                val fulfillmentShipmentToken = findFulfillmentShipmentToken(job)
                val deliveredAt = job.payload.deliveryDate?.let { DateTime.parse(it) } ?: run {
                    logger.warn(
                        "Received ShipBob DELIVERED webhook with null deliveryDate",
                        getShipmentLogMetadata(job, fulfillmentShipmentToken),
                    )
                    clock.currentDateTime()
                }
                if (fulfillmentShipmentToken == null) {
                    val savedBoxDelivery = shipbobShipmentPushStore.markSavedBoxDelivered(
                        job.payload.id.toString(),
                        deliveredAt,
                    )
                    when (savedBoxDelivery) {
                        SavedBoxDelivery.MARKED -> {
                            logger.info("Recorded ShipBob delivery on a saved box", getShipmentLogMetadata(job, null))
                            return JobRun.done("Recorded delivery on saved ShipBob shipment ${job.payload.id}")
                        }
                        SavedBoxDelivery.ALREADY_LINKED -> return JobRun.tryLater(
                            message = "ShipBob shipment ${job.payload.id} was created while recording its delivery",
                        )
                        SavedBoxDelivery.NOT_SAVED -> {
                            logFulfillmentShipmentNotFound(job)
                            return JobRun.skip(
                                "No fulfillment shipment for ShipBob ${job.topic.value} shipment ${job.payload.id}",
                            )
                        }
                    }
                }

                logger.info("Processing ShipBob shipment webhook", getShipmentLogMetadata(job, fulfillmentShipmentToken))
                fulfillmentShipmentEventsService.advanceToDelivered(fulfillmentShipmentToken, deliveredAt)
            }

            ShipbobWebhookTopic.SHIPMENT_ON_HOLD,
            ShipbobWebhookTopic.SHIPMENT_CANCELED,
            -> {
                if (job.topic == ShipbobWebhookTopic.SHIPMENT_ON_HOLD) {
                    markFulfillmentRequestException(job)
                }
                val fulfillmentShipmentToken = findFulfillmentShipmentToken(job)
                if (fulfillmentShipmentToken == null) {
                    logFulfillmentShipmentNotFound(job)
                    return JobRun.skip(
                        "No fulfillment shipment for ShipBob ${job.topic.value} shipment ${job.payload.id}",
                    )
                }

                logger.info("Processing ShipBob shipment webhook", getShipmentLogMetadata(job, fulfillmentShipmentToken))
                if (job.topic == ShipbobWebhookTopic.SHIPMENT_ON_HOLD) {
                    fulfillmentShipmentEventsService.setOnHoldByToken(fulfillmentShipmentToken)
                } else {
                    fulfillmentShipmentEventsService.cancelByToken(fulfillmentShipmentToken)
                }
            }

            ShipbobWebhookTopic.SHIPMENT_EXCEPTION -> {
                logger.info("Processing ShipBob shipment webhook", getShipmentLogMetadata(job, fulfillmentShipmentToken = null))
                markFulfillmentRequestException(job)
            }

            ShipbobWebhookTopic.SHIPPED -> {
                logger.warn("Received SHIPPED topic in ShipbobShipmentEventJob - this should be handled by ShipbobOrderShippedEventJob")
            }
        }

        return JobRun.done()
    }

    private fun markFulfillmentRequestException(job: ShipbobShipmentEventJob) {
        val fulfillmentRequestToken = job.payload.referenceId?.toTokenOrNull<FULFILLMENT_REQUEST>() ?: return
        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenOrNullForUpdate(
                session,
                fulfillmentRequestToken,
            ) ?: return@callPrimary
            if (
                FulfillmentRequestSourceResolver.isBrandOrderReference(
                    dbFulfillmentRequest.sourceOrderReferenceId,
                ) &&
                FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken).isEmpty()
            ) {
                dbFulfillmentRequest.markVendorExceptionIfProcessing()
            }
        }
    }

    private fun findFulfillmentShipmentToken(job: ShipbobShipmentEventJob): Token<FULFILLMENT_SHIPMENT>? {
        val externalShipmentId = job.payload.id?.toString()
            ?: error("ShipBob ${job.topic.value} webhook job has null shipment id")
        return fulfillmentShipmentEventsService.findShipmentTokenByVendorAndExternalShipmentId(
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            externalShipmentId = externalShipmentId,
        )
    }

    private fun getShipmentLogMetadata(
        job: ShipbobShipmentEventJob,
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>?,
    ): Map<String, Any> = buildMap {
        fulfillmentShipmentToken?.let { put("fulfillmentShipmentToken", it.id) }
        put("topic", job.topic.value)
        put("externalShipmentId", job.payload.id.toString())
        put("shipbobOrderId", job.payload.orderId.toString())
        put("referenceId", job.payload.referenceId.toString())
        put("status", job.payload.status.toString())
    }

    private fun logFulfillmentShipmentNotFound(job: ShipbobShipmentEventJob) {
        logger.warn(
            message = "ShipBob shipment webhook could not find matching fulfillment shipment",
            metadata = mapOf(
                "externalShipmentId" to job.payload.id.toString(),
                "topic" to job.topic.value,
                "shipbobOrderId" to job.payload.orderId.toString(),
                "referenceId" to job.payload.referenceId.toString(),
                "fulfillmentVendor" to FulfillmentVendor.SHIPBOB.name,
            ),
        )
    }
}
