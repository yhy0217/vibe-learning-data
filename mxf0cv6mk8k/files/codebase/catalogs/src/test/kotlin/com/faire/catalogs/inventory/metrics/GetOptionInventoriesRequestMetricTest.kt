package com.faire.catalogs.inventory.metrics

import com.faire.catalogs.inventory.metrics.GetOptionInventoriesRequestMetric.Labels
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.SortOrder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class GetOptionInventoriesRequestMetricTest {

    @Test
    fun `records the requested sort dimensions`() {
        GetOptionInventoriesRequestMetric.record(
            request = GetOptionInventoriesRequest(sortBy = SortBy.SKU, sortOrder = SortOrder.DESC),
            query = null,
        )

        assertThatMetric(GetOptionInventoriesRequestMetric)
            .withLabels(
                Labels.STATE.withAnyValue,
                Labels.FILTER_BY.withAnyValue,
                Labels.HAS_EFFECTIVE_LIFECYCLE.withAnyValue,
                Labels.HAS_QUERY.withAnyValue,
                Labels.SORT_BY withValue SortBy.SKU,
                Labels.SORT_ORDER withValue SortOrder.DESC,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records the applied defaults when sort is unset`() {
        GetOptionInventoriesRequestMetric.record(
            request = GetOptionInventoriesRequest(),
            query = null,
        )

        assertThatMetric(GetOptionInventoriesRequestMetric)
            .withLabels(
                Labels.STATE.withAnyValue,
                Labels.FILTER_BY.withAnyValue,
                Labels.HAS_EFFECTIVE_LIFECYCLE.withAnyValue,
                Labels.HAS_QUERY.withAnyValue,
                Labels.SORT_BY withValue SortBy.NAME,
                Labels.SORT_ORDER withValue SortOrder.ASC,
            )
            .hasCountOf(1)
    }
}
