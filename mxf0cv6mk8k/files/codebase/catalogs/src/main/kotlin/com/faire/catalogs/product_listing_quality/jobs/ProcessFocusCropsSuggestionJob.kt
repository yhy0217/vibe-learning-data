package com.faire.catalogs.product_listing_quality.jobs

import com.faire.catalogs.product_listing_quality.ProcessFocusCropsSuggestionHandler
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation

/**
 * Job for processing FOCUS crop suggestions from Data Science.
 *
 * See [ProcessFocusCropsSuggestionHandler] for details on how this job is processed.
 *
 * Details about FOCUS: https://docs.google.com/document/d/1N5y9XA9tvHbMYxWr6UtFwCeQQmrw2SC60hoUW_AcTF8
 */
@DataSciencePublishedJob
data class ProcessFocusCropsSuggestionJob(
    val productToken: String,
    val imageToken: String,
    val ar1x1x: Int?,
    val ar1x1y: Int?,
    val ar1x1Width: Int?,
    val ar1x1Height: Int?,
    val ar3x4x: Int?,
    val ar3x4y: Int?,
    val ar3x4Width: Int?,
    val ar3x4Height: Int?,
    val modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion,
    val shouldAutoApplySuggestion: Boolean,
) : MqJob
