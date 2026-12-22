package com.faire.search.events

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SearchMissionsDynamoChangeEventOutcomeMetric :
    LongCounterMetric<SearchMissionsDynamoChangeEventOutcomeMetric>(
        MetricDefinition(
            name = "faire.layout.search_missions_dynamo_change_event.email_candidate_outcome",
            description = "Whether a search_missions change event published a search mission email candidate job.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.SEARCH,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
    object Labels : MetricLabels<SearchMissionsDynamoChangeEventOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the event was skipped, published a job, or failed on the email candidate path.",
        )
    }

    enum class Outcome {
        EVENT_SKIPPED_SETTING_OFF,
        EVENT_SKIPPED_UNCHANGED,
        EVENT_SKIPPED_NO_NEW_MISSIONS,
        JOB_PUBLISHED,
        EMAIL_PATH_FAILED,
    }
}
