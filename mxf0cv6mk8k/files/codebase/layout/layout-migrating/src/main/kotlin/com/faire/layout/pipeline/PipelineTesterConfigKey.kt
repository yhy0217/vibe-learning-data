package com.faire.layout.pipeline

import com.faire.core.env.ConfigKey
import com.faire.core.env.ConfigKeyData

enum class PipelineTesterConfigKey(
    internal val defaultValue: String?,
) : ConfigKey by ConfigKeyData(defaultValue) {

    /**
     * Number of ranking entities to run through the pipeline on inference service.
     */
    TEST_PIPELINE_ON_INFERENCE_SERVICE_SAMPLE_SIZE("0"),

    TEST_PIPELINE_ON_INFERENCE_PIPELINE_NAME("ConsolidatedRankerV1"),

    TEST_PIPELINE_ON_INFERENCE_SOURCE("more_from_brand"),
}
