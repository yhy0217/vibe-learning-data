package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.orders.brand_orders.BrandOrderStateConstants.SHIPPED_ORDER_STATES
import com.faire.proto.data.BrandOrder

/**
 * Brand-order states for which Faire should not create additional FBF shipments for a ShipBob order.
 * Past-ship-point states risk incomplete retailer-facing shipped state and payment/shipping locks;
 * canceled orders are rejected by backend create/update.
 */
internal object ShipbobBrandOrderShipmentGate {
    private const val EXISTING_FBF_SHIPMENT_UPDATE_REJECTION =
        "Updates not allowed to existing FBF shipments"
    private const val TRACKING_CODE_IN_USE_REJECTION = "was used for another order"

    private const val BRAND_ORDER_STATE_SHIPMENT_CREATION_REJECTION =
        "FBF shipment creation refused for brand order"

    // The brand order already has shipments from another fulfillment method, usually because it was moved off FBF
    // after the ShipBob order was created, so it can never take an FBF shipment.
    private const val MIXED_FULFILLMENT_METHODS_REJECTION =
        "Cannot mix fulfillment methods. Brand order contains non-FBF shipments."

    fun shouldRefuseShipmentCreation(state: BrandOrder.State): Boolean =
        isCanceled(state) || isPastShipPoint(state)

    fun isExistingShipmentUpdateRejection(exception: ApiException): Boolean =
        isBadRequestContaining(exception, EXISTING_FBF_SHIPMENT_UPDATE_REJECTION)

    fun isBrandOrderStateShipmentCreationRejection(exception: ApiException): Boolean =
        isBadRequestContaining(exception, BRAND_ORDER_STATE_SHIPMENT_CREATION_REJECTION)

    private fun isBadRequestContaining(exception: ApiException, message: String): Boolean =
        exception.statusCode == 400 && (exception.message?.contains(message) == true)

    fun isMixedFulfillmentMethodsRejection(exception: ApiException): Boolean =
        isBadRequestContaining(exception, MIXED_FULFILLMENT_METHODS_REJECTION)

    fun isTrackingCodeInUseRejection(exception: ApiException): Boolean =
        exception.statusCode == 400 &&
            (exception.message?.contains(TRACKING_CODE_IN_USE_REJECTION) == true)

    private fun isPastShipPoint(state: BrandOrder.State): Boolean = state in SHIPPED_ORDER_STATES

    private fun isCanceled(state: BrandOrder.State): Boolean = state == BrandOrder.State.CANCELED
}
