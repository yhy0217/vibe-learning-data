package com.faire.catalogs.product_listing_quality.jobs

import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.MqJob

/**
 * Job to mark an auto-crop recommendation as stale after a product update.
 *
 * This is published by [ProductUpdateRecommendationListener] when a product's images change.
 */
data class MarkAutoCropRecommendationStaleJob(
    val productToken: Token<TokenType.PRODUCT>,
) : MqJob
