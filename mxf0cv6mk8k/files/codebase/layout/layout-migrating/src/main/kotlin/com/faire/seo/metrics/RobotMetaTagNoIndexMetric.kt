package com.faire.seo.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RobotMetaTagNoIndexMetric : LongCounterMetric<RobotMetaTagNoIndexMetric>(
    MetricDefinition(
        name = "faire.seo.robot_meta_tag.noindex",
        description = "Counts noindex responses served to SEO-relevant bots by page type and reason.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.SEO,
        labels = listOf(Labels.PAGE_TYPE, Labels.NO_INDEX_REASON),
    ),
) {
    enum class NoIndexReason {
        SIGN_IN_OR_SIGN_UP_PARAM,
        FAIRE_DIRECT_BRAND_PARAM,
        NON_WWW_SUBDOMAIN,
        DEFAULT_TAG,
        UNKNOWN,
    }

    object Labels : MetricLabels<RobotMetaTagNoIndexMetric>() {
        val PAGE_TYPE = enumLabel<RobotMetaTagPageType>("page_type")
        val NO_INDEX_REASON = enumLabel<NoIndexReason>("no_index_reason")
    }
}
