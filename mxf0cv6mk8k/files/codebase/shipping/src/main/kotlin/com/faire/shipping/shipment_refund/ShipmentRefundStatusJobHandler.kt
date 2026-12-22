package com.faire.shipping.shipment_refund

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.api.EasyPostShippingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

internal data class EasyPostRefundStatusShipmentJob(
    val easyPostShipmentIds: List<String>,
) : MqJob

/** Attempts to secure a refund to Faire for a shipment from a shipping vendor */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRefundStatusJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val easyPostClient: EasyPostShippingClient,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : JobHandler<EasyPostRefundStatusShipmentJob> {
    override fun handle(job: EasyPostRefundStatusShipmentJob): JobRun {
        shipmentOwnerRouter.forEachEasyPostShipmentOwnerBucket(job.easyPostShipmentIds) { easyPostShipmentIds ->
            val easyPostShipmentIdToProvider = transactor.callPrimaryReadOnly { session ->
                ShippingShipmentQueries.findByEasyPostShipmentIds(session, easyPostShipmentIds)
                    .associate { it.easyPostShipmentId!! to it.provider }
            }

            for (easyPostShipmentId in easyPostShipmentIds) {
                val provider = easyPostShipmentIdToProvider[easyPostShipmentId]
                if (provider == null) {
                    logger.warn("no provider found for shipment: $easyPostShipmentId")
                    continue
                }

                val userType = if (provider == ShipmentCarrier.UPS_DAP) {
                    EasyPostUserType.CHILD_USER
                } else {
                    EasyPostUserType.PARENT_USER
                }
                val easyPostShipment = easyPostClient.getShipment(userType, easyPostShipmentId)
                if (easyPostShipment == null) {
                    logger.warn("failed to retrieve shipment: $easyPostShipmentId, provider: $provider")
                    continue
                }

                transactor.callPrimary { session ->
                    val dbEasyPostShipment = ShippingShipmentQueries.findByEasyPostShipmentId(session, easyPostShipmentId)
                        .firstNotNullOfOrNull { it.easyPostShipment }
                    if (dbEasyPostShipment != null && dbEasyPostShipment.refundStatus != easyPostShipment.refund_status) {
                        dbEasyPostShipment.refundStatus = easyPostShipment.refund_status
                        session.update(dbEasyPostShipment)
                    }
                }
            }
        }

        return JobRun.done()
    }
}
