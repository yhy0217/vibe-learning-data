package com.faire.seo.tasks.ai_content.discover_page.metrics

import com.faire.address.Country
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DiscoverPageMetaDescriptionQueryMetric : LongCounterMetric<DiscoverPageMetaDescriptionQueryMetric>(
    MetricDefinition(
        name = "faire.seo.discover_page_meta_description.query",
        description = "Number of discover-page keywords missing a meta description in DynamoDB, by country. " +
            "This task/job will generate descriptions for these keywords.",
        unit = MetricUnit.ITEM,
        productArea = ProductArea.SEO,
        labels = listOf(Labels.PIPELINE, Labels.RESULT, Labels.COUNTRY),
    ),
) {
    object Labels : MetricLabels<DiscoverPageMetaDescriptionQueryMetric>() {
        val PIPELINE = enumLabel<Pipeline>("pipeline")
        val RESULT = enumLabel<Result>("result")
        val COUNTRY = enumLabel<Country>("country")
    }

    enum class Pipeline {
        SAMPLE_EXPORT,
        KEYWORD_SCAN,
    }

    enum class Result {
        NEEDS_META_DESCRIPTION,
        SUCCESS,
        FAILURE,
    }
}
