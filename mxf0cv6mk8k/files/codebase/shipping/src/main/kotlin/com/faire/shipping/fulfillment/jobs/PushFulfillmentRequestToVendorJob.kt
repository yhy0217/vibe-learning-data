package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.MqJob

data class PushFulfillmentRequestToVendorJob(
    val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
) : MqJob
