package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.MqJob

/**
 * Reconciles a ShipBob order that was pushed but never got a fulfillment shipment, e.g. because the order.shipped
 * webhook was missed or rejected.
 */
internal data class ShipbobReconcileStuckOrderJob(
    val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
) : MqJob
