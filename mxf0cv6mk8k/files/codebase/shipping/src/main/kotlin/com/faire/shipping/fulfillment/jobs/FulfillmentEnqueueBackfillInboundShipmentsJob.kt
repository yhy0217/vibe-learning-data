package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

data class FulfillmentEnqueueBackfillInboundShipmentsJob(
    val brandToken: Token<BRAND>,
) : MqJob
