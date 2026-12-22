package com.faire.misk.settings.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object EdgeSettingRecordedMetric :
    LongCounterMetric<EdgeSettingRecordedMetric>(
        MetricDefinition(
            name = "faire.edge_setting.recorded",
            description = "The number of times a setting was not recorded.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.SETTINGS,
            sharedLabels = labelsOf(
                EdgeSettingLabelScope.Labels.SETTING_NAME,
                EdgeSettingLabelScope.Labels.ASSIGNED_BUCKET,
            ),
        ),
    ),
    EdgeSettingLabelScope
