package com.faire.catalogs.product_listing_quality.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.product_listing_quality.ImageOrderingModelVersion

/**
 * Job to apply the image-ordering ("second image") tag to a product image for the SIP experiment.
 */
@DataSciencePublishedJob
data class ProcessSecondImageSuggestionJob(
    val productToken: String,
    val imageToken: String,
    val modelVersion: ImageOrderingModelVersion? = null,
) : MqJob
