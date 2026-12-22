package com.faire.search

import com.faire.app.AppHeaders
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.session.RequestInformation
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_IDENTIFIER
import com.faire.search.LayoutSDUISearchPageMetric.Labels.APP_OS
import com.faire.search.LayoutSDUISearchPageMetric.Labels.ERROR_STAGE
import com.faire.search.LayoutSDUISearchPageMetric.Labels.PATH

internal object LayoutSDUISearchPageMetric : LongCounterMetric<LayoutSDUISearchPageMetric>(
    MetricDefinition(
        name = "faire.layout_sdui_page.errors",
        description = "Records potential errors in layout service SDUI pages",
        unit = MetricUnit.HIT,
        productArea = ProductArea.LAYOUT_SERVICE,
        labels = listOf(
            APP_OS,
            APP_IDENTIFIER,
            ERROR_STAGE,
            PATH,
        ),
    ),
) {
    object Labels : MetricLabels<LayoutSDUISearchPageMetric>() {
        val APP_OS = enumLabelOptional<AppHeaders.MobileAppOS>("app_os")
        val APP_IDENTIFIER = stringLabelOptional("app_identifier")
        val ERROR_STAGE = enumLabelOptional<FormatErrorStage>("format_error_stage")
        val PATH = stringLabelOptional("path")
    }

    enum class FormatErrorStage {
        RETRIEVAL,
        ENRICHMENT,
        TILE_CONVERSION,
    }

    fun increment(
        formatErrorStage: FormatErrorStage,
        requestInformation: RequestInformation?,
    ) {
        increment(
            ERROR_STAGE withValue formatErrorStage,
            APP_OS withValue AppHeaders.MobileAppOS.from(requestInformation?.appOS),
            APP_IDENTIFIER withValue requestInformation?.appIdentifier,
            PATH withValue requestInformation?.encodedPath,
        )
    }
}
