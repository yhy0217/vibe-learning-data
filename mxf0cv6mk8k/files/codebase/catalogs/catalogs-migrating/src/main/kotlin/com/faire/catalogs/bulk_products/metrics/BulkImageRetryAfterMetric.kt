package com.faire.catalogs.bulk_products.metrics

import com.faire.catalogs.bulk_products.ParsedRetryAfter
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object BulkImageRetryAfterMetric : LongCounterMetric<BulkImageRetryAfterMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.image_download_rate_limit_response",
        description = "Counts every 429 and 503 answer to a bulk image download attempt, by its Retry-After header",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.STATUS, Labels.HOST_CLASS, Labels.FORM, Labels.WAIT_BUCKET),
    ),
) {
    object Labels : MetricLabels<BulkImageRetryAfterMetric>() {
        val STATUS = statusCodeLabel(name = "status", description = "HTTP status of the response, 429 or 503")
        val HOST_CLASS = stringLabel(name = "host_class", description = "ImageHostClassResolver class name, never the host")
        val FORM = enumLabel<ParsedRetryAfter.Form>(name = "form", description = "Form of the Retry-After header")
        val WAIT_BUCKET = enumLabelOptional<ParsedRetryAfter.WaitBucket>(name = "wait_bucket", description = "Absent when no wait")
    }
}
