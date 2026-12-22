package com.faire.catalogs.products.purchasability.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Enqueued when a brand is activated to check whether any of their products need to be marked as purchasable at.
 */
internal data class BrandProductSetFirstPurchasableAtJob(
    val brandToken: Token<BRAND>,
) : MqJob
