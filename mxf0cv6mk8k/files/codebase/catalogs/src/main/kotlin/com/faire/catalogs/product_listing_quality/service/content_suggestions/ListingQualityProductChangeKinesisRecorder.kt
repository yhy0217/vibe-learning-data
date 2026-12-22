package com.faire.catalogs.product_listing_quality.service.content_suggestions

import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.LQ_PRODUCT_CONTENT_CHANGE_LOG
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Batched Firehose recorder that publishes [ListingQualityProductChangeEvent]s to the listing-quality-owned
 * content change log stream.
 *
 * The stream is source-filtered by [ProductContentChangeEventListener] before records reach this recorder, so
 * volume is roughly 10-25x lower than the generic catalogs entity change log.
 */
@Singleton
internal class ListingQualityProductChangeKinesisRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<ListingQualityProductChangeEvent>(
        DeliveryStreamName.withProduction(LQ_PRODUCT_CONTENT_CHANGE_LOG),
    )
