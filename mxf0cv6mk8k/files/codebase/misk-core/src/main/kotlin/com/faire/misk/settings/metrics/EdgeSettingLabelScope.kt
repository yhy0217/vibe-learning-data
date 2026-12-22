package com.faire.misk.settings.metrics

import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels

internal interface EdgeSettingLabelScope : MetricLabelScope {
    object Labels : MetricLabels<EdgeSettingLabelScope>() {
        val SETTING_NAME = stringLabel(
            name = "setting_name",
            description = "The name of the setting.",
        )
        val ASSIGNED_BUCKET = stringLabel(
            name = "assigned_bucket",
            description = "The bucket assigned in the header.",
        )
    }
}
