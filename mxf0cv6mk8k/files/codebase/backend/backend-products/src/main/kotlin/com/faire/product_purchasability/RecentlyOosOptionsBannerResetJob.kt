package com.faire.product_purchasability

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Job to reset the BRAND_OOS_TO_PREORDER_BANNER_DISMISSED milestone when a product option becomes unpurchasable.
 * This allows the banner to be shown again to the brand.
 */
internal data class RecentlyOosOptionsBannerResetJob(
    val brandToken: Token<BRAND>,
) : MqJob
