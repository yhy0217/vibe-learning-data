package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob

@DataSciencePublishedJob
internal data class EntityResolutionRunFinishedJob(
    val runId: String,
) : MqJob
