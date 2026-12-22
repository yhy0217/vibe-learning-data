package com.faire.layout.pipeline

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object TestInferencePipelineMetric : LongDistributionMetric<TestInferencePipelineMetric>(
    MetricDefinition(
        name = "faire.inference.backend_test_inference_pipeline",
        description = "How long a call to PipelineTesterServiceClient took.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.AWS_SAGEMAKER,
        labels = listOf(
            Labels.PIPELINE_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<TestInferencePipelineMetric>() {
        val PIPELINE_NAME = stringLabel("pipeline_name")
    }
}
