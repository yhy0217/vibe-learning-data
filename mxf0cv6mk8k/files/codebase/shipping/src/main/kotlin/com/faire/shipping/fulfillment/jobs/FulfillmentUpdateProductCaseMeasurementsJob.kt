package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import com.faire.proto.measurements.Measurements

data class FulfillmentUpdateProductCaseMeasurementsJob(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val updates: List<ProductOptionCaseMeasurements>,
) : MqJob

data class ProductOptionCaseMeasurements(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val caseMeasurements: Measurements,
)
