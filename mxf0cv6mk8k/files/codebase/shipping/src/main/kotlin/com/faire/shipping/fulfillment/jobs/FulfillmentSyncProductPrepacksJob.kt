package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

data class FulfillmentSyncProductPrepacksJob(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
) : MqJob
