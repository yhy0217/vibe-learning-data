package com.faire.misk.settings.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object EdgeSettingNotRecordedMetric :
    LongCounterMetric<EdgeSettingNotRecordedMetric>(
        MetricDefinition(
            name = "faire.edge_setting.not_recorded",
            description = "The number of times a setting was not recorded.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.SETTINGS,
            labels = listOf(
                Labels.REASON,
            ),
            sharedLabels = labelsOf(
                EdgeSettingLabelScope.Labels.SETTING_NAME,
                EdgeSettingLabelScope.Labels.ASSIGNED_BUCKET,
            ),
        ),
    ),
    EdgeSettingLabelScope {
    enum class Reason {
        BUCKET_IS_BLANK,
        SETTING_DOES_NOT_EXIST,
        NOT_EDGE_SETTING,
        NO_EXPERIMENT_ID,
    }

    object Labels : MetricLabels<EdgeSettingNotRecordedMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }
}
