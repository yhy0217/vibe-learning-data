package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

data class FulfillmentBackfillInboundShipmentsJob(
    val brandToken: Token<BRAND>,
    val page: Int = 1,
) : MqJob
