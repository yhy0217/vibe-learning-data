package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * This job removes auto crop image tags for all of a brand's product and option images. It is done in response to an
 * exclusion of a brand from image auto-crop performed by CX.
 */
data class RemoveAutoCropsForBrandJob(
    val brandToken: Token<BRAND>,
) : MqJob
