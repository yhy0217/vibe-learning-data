package com.faire.search

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.session.RequestInformation

internal object LayoutSDUISearchPageNoResultsMetric : LongCounterMetric<LayoutSDUISearchPageNoResultsMetric>(
    MetricDefinition(
        name = "faire.layout_sdui_search_page.no_results.count",
        description = "Number of times the server responds with no-results for search page SDUI",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.LAYOUT_SERVICE,
        labels = listOf(Labels.CLIENT_TYPE),
    ),
) {
    object Labels : MetricLabels<LayoutSDUISearchPageNoResultsMetric>() {
        val CLIENT_TYPE = enumLabelOptional<ClientType>(
            name = "client_type",
            description = "The client type (web, iOS, Android)",
        )
    }

    enum class ClientType {
        WEB,
        IOS,
        ANDROID,
    }

    fun increment(requestInformation: RequestInformation?) {
        val clientType = when {
            requestInformation?.isIosApp == true -> ClientType.IOS
            requestInformation?.isAndroidApp == true -> ClientType.ANDROID
            else -> ClientType.WEB
        }
        increment(Labels.CLIENT_TYPE withValue clientType)
    }
}
