package com.faire.shipping.fulfillment.service.shipbob

import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import com.faire.vendor.shipbob.models.ShipbobShipment
import com.faire.vendor.shipbob.models.ShipbobShipmentStatus

/**
 * Decides what a stuck ShipBob order needs. Shipments are only created once the order is fully shipped in ShipBob
 * (mirroring ShipBob's order.shipped webhook, which fires when all labels are printed). Missing packages are created
 * one-by-one; the job handler skips packages that already exist and refuses to create more once the brand order is
 * shipped.
 *
 * [ReconciliationDecision.VendorException] is for orders ShipBob has stopped working on: the order is in Exception, or
 * one of its shipments is in Exception or OnHold. [ReconciliationDecision.Abandon] is for terminal ShipBob states that
 * will never produce shipments; the handler marks the fulfillment request canceled so the scheduled task stops
 * re-enqueueing it.
 */
internal object ShipbobOrderReconciliationResolver {

    sealed class ReconciliationDecision {
        data class Skip(val reason: String) : ReconciliationDecision()

        data class Abandon(val reason: String) : ReconciliationDecision()

        data class VendorException(val reason: String) : ReconciliationDecision()

        data class CreateShipments(val shipments: List<ShipbobShipment>) : ReconciliationDecision()
    }

    private val EXCEPTION_SHIPMENT_STATUSES = setOf(ShipbobShipmentStatus.EXCEPTION, ShipbobShipmentStatus.ON_HOLD)

    private val ACTIVE_ORDER_STATUSES = setOf(
        ShipbobOrderStatus.PROCESSING,
        ShipbobOrderStatus.PARTIALLY_FULFILLED,
        ShipbobOrderStatus.FULFILLED,
    )

    fun reportsActiveFulfillment(order: ShipbobGetOrderResponse): Boolean {
        return order.status in ACTIVE_ORDER_STATUSES && exceptionShipmentIds(order).isEmpty()
    }

    fun resolve(order: ShipbobGetOrderResponse): ReconciliationDecision {
        if (order.status == ShipbobOrderStatus.CANCELLED) {
            return ReconciliationDecision.Abandon("Order ${order.id} is cancelled in ShipBob")
        }
        if (order.status == ShipbobOrderStatus.EXCEPTION) {
            return ReconciliationDecision.VendorException("Order ${order.id} is in exception in ShipBob")
        }

        val exceptionShipmentIds = exceptionShipmentIds(order)
        if (exceptionShipmentIds.isNotEmpty()) {
            return ReconciliationDecision.VendorException(
                "Order ${order.id} has shipments in exception or on hold: $exceptionShipmentIds",
            )
        }

        if (order.status != ShipbobOrderStatus.FULFILLED) {
            return ReconciliationDecision.Skip("Order ${order.id} is not fully shipped (status: ${order.status})")
        }

        val shipments = order.shipments.orEmpty().filter { it.status != ShipbobShipmentStatus.CANCELLED }
        if (shipments.isEmpty()) {
            return ReconciliationDecision.Skip("Order ${order.id} has no non-cancelled shipments")
        }

        val unlabelledShipmentIds = shipments
            .filter { it.tracking?.trackingNumber == null || it.tracking?.carrier == null }
            .map { it.id }
        if (unlabelledShipmentIds.isNotEmpty()) {
            return ReconciliationDecision.Skip(
                "Order ${order.id} has shipments without tracking: $unlabelledShipmentIds",
            )
        }

        return ReconciliationDecision.CreateShipments(shipments)
    }

    private fun exceptionShipmentIds(order: ShipbobGetOrderResponse): List<Long> {
        val shipments = order.shipments.orEmpty()
        return shipments.filter { it.status in EXCEPTION_SHIPMENT_STATUSES }.map { it.id }
    }
}
