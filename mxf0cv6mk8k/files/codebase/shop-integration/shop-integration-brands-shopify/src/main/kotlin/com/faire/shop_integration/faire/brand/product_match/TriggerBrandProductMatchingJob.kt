package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Trigger job published by [com.faire.shop_integration.faire.brand.FaireBrandProductOptionSkuChangedEntityListener]
 * when a Faire product option's SKU is created or updated. Coalesced per [BRAND] by
 * [TriggerBrandProductMatchingJobHandler] (a [com.faire.core.jobqueue.DebouncerJobHandler]) into a
 * single [RunBrandProductMatchingJob] per debounce window.
 */
internal data class TriggerBrandProductMatchingJob(
    val brandToken: Token<BRAND>,
) : MqJob
