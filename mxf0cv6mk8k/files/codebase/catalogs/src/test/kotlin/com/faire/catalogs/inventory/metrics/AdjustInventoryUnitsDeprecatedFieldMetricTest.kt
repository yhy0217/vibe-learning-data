package com.faire.catalogs.inventory.metrics

import com.faire.catalogs.inventory.metrics.AdjustInventoryUnitsDeprecatedFieldMetric.Field
import com.faire.catalogs.inventory.metrics.AdjustInventoryUnitsDeprecatedFieldMetric.Labels
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.InventoryAdjustment
import com.faire.proto.data.Product
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class AdjustInventoryUnitsDeprecatedFieldMetricTest {

    @Test
    fun `records an option-level committed adjustment with its change source`() {
        AdjustInventoryUnitsDeprecatedFieldMetric.record(
            request = AdjustInventoryUnitsRequest(
                adjustments = mapOf(
                    "po_1" to AdjustInventoryUnitsRequest.Adjustment(
                        committed = InventoryAdjustment.Adjustment(quantity = 2L),
                    ),
                ),
            ),
            createdWith = Product.CreatedWith.ORDER_MANAGEMENT,
        )

        assertThatMetric(AdjustInventoryUnitsDeprecatedFieldMetric)
            .withLabels(
                Labels.FIELD withValue Field.OPTION_LEVEL_ADJUSTMENT,
                Labels.CREATED_WITH withValue Product.CreatedWith.ORDER_MANAGEMENT,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records an option-level on-hand adjustment`() {
        AdjustInventoryUnitsDeprecatedFieldMetric.record(
            request = AdjustInventoryUnitsRequest(
                adjustments = mapOf(
                    "po_1" to AdjustInventoryUnitsRequest.Adjustment(
                        onHand = InventoryAdjustment.Adjustment(quantity = 2L),
                    ),
                ),
            ),
            createdWith = Product.CreatedWith.ORDER_MANAGEMENT,
        )

        assertThatMetric(AdjustInventoryUnitsDeprecatedFieldMetric)
            .withLabels(
                Labels.FIELD withValue Field.OPTION_LEVEL_ADJUSTMENT,
                Labels.CREATED_WITH withValue Product.CreatedWith.ORDER_MANAGEMENT,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records a request-level inventory location`() {
        AdjustInventoryUnitsDeprecatedFieldMetric.record(
            request = AdjustInventoryUnitsRequest(inventoryLocationToken = "invl_1"),
            createdWith = null,
        )

        assertThatMetric(AdjustInventoryUnitsDeprecatedFieldMetric)
            .withLabels(
                Labels.FIELD withValue Field.REQUEST_LOCATION,
                Labels.CREATED_WITH withValue null,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records nothing when every adjustment is set per location`() {
        AdjustInventoryUnitsDeprecatedFieldMetric.record(
            request = AdjustInventoryUnitsRequest(
                adjustments = mapOf(
                    "po_1" to AdjustInventoryUnitsRequest.Adjustment(
                        locationAdjustments = listOf(
                            AdjustInventoryUnitsRequest.LocationAdjustment(
                                inventoryLocationToken = "invl_1",
                                committed = InventoryAdjustment.Adjustment(quantity = 2L),
                            ),
                        ),
                    ),
                ),
            ),
            createdWith = Product.CreatedWith.ORDER_MANAGEMENT,
        )

        Field.entries.forEach { field ->
            assertThatMetric(AdjustInventoryUnitsDeprecatedFieldMetric)
                .withLabels(
                    Labels.FIELD withValue field,
                    Labels.CREATED_WITH withValue Product.CreatedWith.ORDER_MANAGEMENT,
                )
                .recordedNoMetrics()
        }
    }
}
