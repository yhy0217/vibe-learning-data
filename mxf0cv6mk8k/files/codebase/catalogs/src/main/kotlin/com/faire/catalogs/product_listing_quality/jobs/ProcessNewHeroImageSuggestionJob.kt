package com.faire.catalogs.product_listing_quality.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation

/**
 * Job to process a new hero image suggestion.
 */
@DataSciencePublishedJob
data class ProcessNewHeroImageSuggestionJob(
    val productToken: String,
    val currentHeroImageToken: String,
    val suggestedHeroImageToken: String,
    val modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion,
    val shouldAutoApplySuggestion: Boolean,
) : MqJob
