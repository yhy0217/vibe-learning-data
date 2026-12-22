package com.faire.vendor.shipbob.push

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_SHIPMENT_PUSH_261112
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.PushOutcome
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPusher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShipmentPushJobHandler @Inject constructor(
    private val shipbobShipmentPusher: ShipbobShipmentPusher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val settings: Settings,
) : JobHandler<ShipbobShipmentPushJob> {

    override fun handle(job: ShipbobShipmentPushJob): JobRun {
        if (!settings.get(ENABLE_SHIPBOB_SHIPMENT_PUSH_261112)) {
            ShipbobShipmentPushMetrics.recordRun(PushOutcome.PAUSED)
            return JobRun.skip("ShipBob shipment push is paused")
        }
        val fulfillmentOrderToken = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, job.fulfillmentRequestToken)?.fulfillmentOrderToken
        }
        if (fulfillmentOrderToken == null) {
            logger.error(
                "No fulfillment order found for a ShipBob push",
                mapOf("fulfillmentRequestToken" to job.fulfillmentRequestToken.id),
            )
            ShipbobShipmentPushMetrics.recordRun(PushOutcome.NO_FULFILLMENT_ORDER)
            return JobRun.done("No fulfillment order found for fulfillment request ${job.fulfillmentRequestToken.id}")
        }
        return shipbobShipmentPusher.push(job.fulfillmentRequestToken, fulfillmentOrderToken)
    }
}
