package com.faire.catalogs.bulk_products.metrics

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

/**
 * Shows how often image URLs from spreadsheets fail to download and why, broken down by the kind of host brands link
 * to, so failures can be traced to a hosting provider without logging raw URLs.
 */
internal object BulkImageDownloadMetric :
    LongCounterMetric<BulkImageDownloadMetric>(
        MetricDefinition(
            name = "faire.brand_bulk_products.image_download",
            description = """
                Counts image URL downloads attempted by the bulk import image matcher, by outcome, failure reason and host
                class. Retries of one URL count once.
            """.trimIndent(),
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            labels = listOf(Labels.OUTCOME, Labels.REASON, Labels.HOST_CLASS),
            sharedLabels = labelsOf(
                BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS,
                BulkImageIngestionLabelScope.Labels.DRY_RUN,
            ),
        ),
    ),
    BulkImageIngestionLabelScope {
    enum class Outcome {
        SUCCEEDED,
        FAILED,
    }

    /**
     * The file-sharing classes from [WETRANSFER] to [CANVA] get no special link handling; they exist to measure how often
     * brands paste links from those hosts and how the downloads end, before deciding which hosts deserve a clearer error
     * message or a link rewrite.
     */
    enum class HostClass {
        DROPBOX,
        GOOGLE_DRIVE,
        SHOPIFY_CDN,
        ETSY_CDN,
        IMAGE_PROXY,
        WETRANSFER,
        ONEDRIVE_SHAREPOINT,
        BOX,
        PCLOUD,
        GOOGLE_PHOTOS,
        ICLOUD,
        CANVA,
        OTHER,
    }

    object Labels : MetricLabels<BulkImageDownloadMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the image was downloaded and passed validation",
        )
        val REASON = enumLabelOptional<BulkImageFailureReason>(
            name = "reason",
            description = "Why the download failed; absent for successful downloads",
        )
        val HOST_CLASS = enumLabel<HostClass>(
            name = "host_class",
            description = "Class of the host in the spreadsheet cell's URL",
        )
    }
}
