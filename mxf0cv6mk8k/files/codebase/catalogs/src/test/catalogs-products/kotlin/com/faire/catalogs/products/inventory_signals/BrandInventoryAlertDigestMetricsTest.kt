package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.DeliveryAction
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestEligibilityMetric.ExperimentArm
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestMetric.Outcome
import com.faire.catalogs.products.inventory_signals.metrics.BrandInventoryAlertDigestRowMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class BrandInventoryAlertDigestMetricsTest {

    @Test
    fun `digest runs are counted by outcome`() {
        BrandInventoryAlertDigestMetric.record(Outcome.SENT)
        BrandInventoryAlertDigestMetric.record(Outcome.SENT)
        BrandInventoryAlertDigestMetric.record(Outcome.DEFERRED)

        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.SENT)
            .hasCountOf(2)
        assertThatMetric(BrandInventoryAlertDigestMetric)
            .withLabels(BrandInventoryAlertDigestMetric.Labels.OUTCOME withValue Outcome.DEFERRED)
            .hasCountOf(1)
    }

    @Test
    fun `resolved rows are counted by reason`() {
        BrandInventoryAlertDigestRowMetric.recordRows(ProductInventoryStatusTransitionReason.SENT, 3)
        BrandInventoryAlertDigestRowMetric.recordRows(ProductInventoryStatusTransitionReason.SUPERSEDED, 2)

        assertThatMetric(BrandInventoryAlertDigestRowMetric)
            .withLabels(
                BrandInventoryAlertDigestRowMetric.Labels.REASON withValue ProductInventoryStatusTransitionReason.SENT,
            )
            .hasCountOf(3)
        assertThatMetric(BrandInventoryAlertDigestRowMetric)
            .withLabels(
                BrandInventoryAlertDigestRowMetric.Labels.REASON withValue
                    ProductInventoryStatusTransitionReason.SUPERSEDED,
            )
            .hasCountOf(2)
    }

    @Test
    fun `eligible digests are counted by arm, prior exposure, and delivery action`() {
        BrandInventoryAlertDigestEligibilityMetric.record(
            arm = ExperimentArm.TREATMENT,
            priorExposed = true,
            deliveryAction = DeliveryAction.SENT,
        )
        BrandInventoryAlertDigestEligibilityMetric.record(
            arm = ExperimentArm.CONTROL,
            priorExposed = false,
            deliveryAction = DeliveryAction.CONTROL_SUPPRESSED,
        )

        assertThatMetric(BrandInventoryAlertDigestEligibilityMetric)
            .withLabels(
                BrandInventoryAlertDigestEligibilityMetric.Labels.ARM withValue ExperimentArm.TREATMENT,
                BrandInventoryAlertDigestEligibilityMetric.Labels.PRIOR_EXPOSED withValue true,
                BrandInventoryAlertDigestEligibilityMetric.Labels.DELIVERY_ACTION withValue DeliveryAction.SENT,
            )
            .hasCountOf(1)
        assertThatMetric(BrandInventoryAlertDigestEligibilityMetric)
            .withLabels(
                BrandInventoryAlertDigestEligibilityMetric.Labels.ARM withValue ExperimentArm.CONTROL,
                BrandInventoryAlertDigestEligibilityMetric.Labels.PRIOR_EXPOSED withValue false,
                BrandInventoryAlertDigestEligibilityMetric.Labels.DELIVERY_ACTION withValue
                    DeliveryAction.CONTROL_SUPPRESSED,
            )
            .hasCountOf(1)
    }
}
