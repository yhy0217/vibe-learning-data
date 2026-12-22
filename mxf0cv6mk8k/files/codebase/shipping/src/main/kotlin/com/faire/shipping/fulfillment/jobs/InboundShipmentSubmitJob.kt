package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.jobqueue.MqJob

data class InboundShipmentSubmitJob(
    val inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    val brandToken: Token<BRAND>,
) : MqJob
