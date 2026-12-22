package com.faire.catalogs.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.SortOrder
import com.faire.proto.data.GetOptionInventoriesRequest.State as RequestState

internal object GetOptionInventoriesRequestMetric : LongCounterMetric<GetOptionInventoriesRequestMetric>(
    MetricDefinition(
        name = "faire.catalogs.product_inventory.options.request",
        description = "Counts GetOptionInventories requests tagged by filter and sort dimensions.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.INVENTORY,
        labels = listOf(
            Labels.STATE,
            Labels.FILTER_BY,
            Labels.HAS_EFFECTIVE_LIFECYCLE,
            Labels.HAS_QUERY,
            Labels.SORT_BY,
            Labels.SORT_ORDER,
        ),
    ),
) {
    fun record(request: GetOptionInventoriesRequest, query: String?) {
        increment(
            Labels.STATE withValue request.state.toMetricState(),
            Labels.FILTER_BY withValue (request.filterBy ?: FilterBy.FILTER_BY_UNKNOWN),
            Labels.HAS_EFFECTIVE_LIFECYCLE withValue (request.effectiveLifecycleState != null),
            Labels.HAS_QUERY withValue (query != null),
            Labels.SORT_BY withValue (request.sortBy ?: SortBy.NAME),
            Labels.SORT_ORDER withValue (request.sortOrder ?: SortOrder.ASC),
        )
    }

    enum class State {
        UNSET,
        ACTIVE,
        OUT_OF_STOCK,
        BACKORDERED,
        INACTIVE,
        AVAILABILITY_OUT_OF_STOCK,
        AVAILABILITY_IN_STOCK,
        ORDERABILITY_PREORDER,
        AVAILABILITY_UNPUBLISHED,
        OTHER,
    }

    object Labels : MetricLabels<GetOptionInventoriesRequestMetric>() {
        val STATE = enumLabel<State>("state")
        val FILTER_BY = enumLabel<FilterBy>("filter_by")
        val HAS_EFFECTIVE_LIFECYCLE = booleanLabel("has_effective_lifecycle")
        val HAS_QUERY = booleanLabel("has_query")
        val SORT_BY = enumLabel<SortBy>("sort_by")
        val SORT_ORDER = enumLabel<SortOrder>("sort_order")
    }

    private val metricStatesByName = State.entries
        .asSequence()
        .filter { it != State.UNSET && it != State.OTHER }
        .associateBy { it.name }

    private fun RequestState?.toMetricState(): State =
        this?.let { metricStatesByName[it.name] ?: State.OTHER } ?: State.UNSET
}
