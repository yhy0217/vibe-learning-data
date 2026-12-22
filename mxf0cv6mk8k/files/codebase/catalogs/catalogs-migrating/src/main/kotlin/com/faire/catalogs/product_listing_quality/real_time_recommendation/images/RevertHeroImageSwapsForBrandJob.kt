package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * This job reverts hero image swap (HIS) suggestions for all of a brand's products. It is done in response to
 * an exclusion of a brand from hero image swaps performed by CX.
 */
data class RevertHeroImageSwapsForBrandJob(
    val brandToken: Token<BRAND>,
) : MqJob
