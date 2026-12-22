package com.faire.catalogs.product_listing_quality.jobs

import com.faire.catalogs.product_listing_quality.service.ProductUpdateRecommendationListener
import com.faire.core.jobqueue.MqJob

/**
 * Job to check if a hero image suggestion should be marked as stale after a product update.
 *
 * This is published by [ProductUpdateRecommendationListener] when a product's images change.
 */
data class MarkHeroImageSuggestionStaleJob(
    val productToken: String,
) : MqJob
