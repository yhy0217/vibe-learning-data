package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Brand-level SKU matching job emitted by [TriggerBrandProductMatchingJobHandler] after debouncing.
 * Handled by [RunBrandProductMatchingJobHandler], which validates and runs the automatic SKU matcher across
 * all SKUs for the brand's active brand link.
 */
internal data class RunBrandProductMatchingJob(
    val brandToken: Token<BRAND>,
) : MqJob
