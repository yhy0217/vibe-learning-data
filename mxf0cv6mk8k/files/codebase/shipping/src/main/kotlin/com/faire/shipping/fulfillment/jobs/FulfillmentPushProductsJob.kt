package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob
import com.faire.shipping.proto.FulfillmentVendor

data class FulfillmentPushProductsJob(
    val brandToken: Token<BRAND>,
    val fulfillmentVendor: FulfillmentVendor,
    val catalogsListProductsPageSize: Int,
    val catalogsListProductsPageToken: String?,
) : MqJob
