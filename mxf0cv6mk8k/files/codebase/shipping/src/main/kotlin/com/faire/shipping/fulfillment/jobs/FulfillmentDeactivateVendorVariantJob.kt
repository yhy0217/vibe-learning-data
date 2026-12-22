package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

data class FulfillmentDeactivateVendorVariantJob(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val optionName: String? = null,
    val brandCode: String? = null,
) : MqJob
