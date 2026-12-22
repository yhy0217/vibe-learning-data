package com.faire.shipping.shipment_refund

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostUserType
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.metrics.ShipmentRefundRequestedMetric
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

internal data class EasyPostRefundShipmentJob(
    val shipmentTokens: List<Token<SHIPMENT>>,
) : MqJob

/** Attempts to secure a refund to Faire for a shipment from a shipping vendor */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRefundJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val easyPostClient: EasyPostShippingClient,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : JobHandler<EasyPostRefundShipmentJob> {
    override fun handle(job: EasyPostRefundShipmentJob): JobRun {
        shipmentOwnerRouter.forEachShipmentOwnerBucket(job.shipmentTokens, { it }) { bucket ->
            val easyPostShipmentIds = transactor.callPrimaryReadOnly { session ->
                ShippingShipmentQueries.findByTokens(session, bucket).asSequence()
                    .filter { it.easyPostShipmentId != null }
                    .map { it.token to EasyPostShipmentProviderInfo(it.provider, it.easyPostShipmentId!!) }
                    .distinctBy { (_, easyPostShipmentProviderInfo) -> easyPostShipmentProviderInfo.easyPostShipmentId }
                    .toList()
            }

            for ((shipmentToken, easyPostShipmentProviderInfo) in easyPostShipmentIds) {
                val easyPostShipmentId = easyPostShipmentProviderInfo.easyPostShipmentId
                val provider = easyPostShipmentProviderInfo.provider
                val refundStatus = refund(provider, easyPostShipmentId)
                ShipmentRefundRequestedMetric.increment(
                    ShipmentRefundRequestedMetric.Labels.PROVIDER withValue (provider?.name ?: "UNKNOWN"),
                    ShipmentRefundRequestedMetric.Labels.REFUND_STATUS withValue
                        (refundStatus?.name ?: "request_failed"),
                )

                transactor.callPrimary { session ->
                    val shipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
                    val dbEasyPostShipment = shipment.easyPostShipment
                    if (dbEasyPostShipment != null && dbEasyPostShipment.refundStatus != refundStatus) {
                        dbEasyPostShipment.refundStatus = refundStatus
                        session.update(dbEasyPostShipment)
                    }
                }
            }
        }

        return JobRun.done()
    }

    private fun refund(provider: ShipmentCarrier?, easyPostShipmentId: String): EasyPostShipment.RefundStatus? {
        val userType = if (provider == ShipmentCarrier.UPS_DAP) {
            EasyPostUserType.CHILD_USER
        } else {
            EasyPostUserType.PARENT_USER
        }
        return try {
            easyPostClient.refundShipment(userType, easyPostShipmentId).refund_status
        } catch (e: EasyPostShipmentServiceException) {
            logger.warn(e, "Failed to request refund from easy post for shipment: $easyPostShipmentId, provider: $provider")
            // this error code means that the shipment has either been shipped or has not been processed before cancelling
            if (e.type == EasyPostShipmentServiceException.Type.REFUND_UNAVAILABLE) {
                EasyPostShipment.RefundStatus.rejected
            } else {
                null
            }
        } catch (e: ApiException) {
            // potentially transient error
            logger.warn(e, "Failed to request refund from easy post for shipment: $easyPostShipmentId, provider: $provider")
            null
        }
    }

    private data class EasyPostShipmentProviderInfo(
        val provider: ShipmentCarrier?,
        val easyPostShipmentId: String,
    )
}
