package com.faire.catalogs.products.sale_state.listeners.jobs

import com.faire.catalogs.products.sale_state.listeners.service.ProductOptionStateToPurchasabilityTransitionType
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import org.joda.time.DateTime

/**
 * Job to handle product option purchasability tracking updates
 */
internal data class ProductOptionPurchasabilityTrackingJob(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val stateToPurchasabilityTransitionType: ProductOptionStateToPurchasabilityTransitionType,
    val eventDateTime: DateTime,
) : MqJob
