package com.faire.catalogs.product_listing_quality.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.product_listing_quality.ImageOrderingModelVersion

/** Job to tag the images suggested for the second, third and fourth PDP image slots. */
@DataSciencePublishedJob
data class ProcessImageOrderingSuggestionJob(
    val productToken: String,
    val secondImageToken: String,
    val thirdImageToken: String,
    val fourthImageToken: String,
    val modelVersion: ImageOrderingModelVersion? = null,
) : MqJob
