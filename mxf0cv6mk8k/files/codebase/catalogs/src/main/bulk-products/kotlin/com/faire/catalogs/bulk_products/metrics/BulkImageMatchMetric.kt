package com.faire.catalogs.bulk_products.metrics

import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.settings.BulkImageMatcher
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

/**
 * Shows which matching path resolves the image references in brands' spreadsheets, so changes to matching can be
 * judged by how many references move off [Path.UNMATCHED].
 */
internal object BulkImageMatchMetric :
    LongCounterMetric<BulkImageMatchMetric>(
        MetricDefinition(
            name = "faire.brand_bulk_products.image_match",
            description = "Counts distinct image references in a bulk import chunk by the path that matched them",
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            labels = listOf(Labels.PATH),
            sharedLabels = labelsOf(
                BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS,
                BulkImageIngestionLabelScope.Labels.DRY_RUN,
            ),
        ),
    ),
    BulkImageIngestionLabelScope {
    enum class Path {
        REUSED,
        EXACT_NAME,
        NAME_WITHOUT_EXTENSION,
        PRODUCT_NAME,
        DOWNLOADED,
        UNMATCHED,
        SKU,
        STYLE_CODE,
        IDENTIFIER_SUFFIX,
        NORMALISED_PRODUCT_NAME,
        UNKNOWN_MATCHER,
        ;

        companion object {
            /** Unknown names are counted, never thrown, because matcher names come from an enum that can grow. */
            fun ofAssignedMatcherName(matcherName: String): Path = when (matcherName) {
                AssignedImage.PRODUCT_NAME_MATCHER_NAME -> PRODUCT_NAME
                BulkImageMatcher.SKU.name -> SKU
                BulkImageMatcher.STYLE_CODE.name -> STYLE_CODE
                BulkImageMatcher.IDENTIFIER_SUFFIX.name -> IDENTIFIER_SUFFIX
                BulkImageMatcher.NORMALISED_PRODUCT_NAME.name -> NORMALISED_PRODUCT_NAME
                else -> UNKNOWN_MATCHER
            }
        }
    }

    object Labels : MetricLabels<BulkImageMatchMetric>() {
        val PATH = enumLabel<Path>(
            name = "path",
            description = "How the reference was matched, or UNMATCHED when no upload, existing image or download fit",
        )
    }
}
