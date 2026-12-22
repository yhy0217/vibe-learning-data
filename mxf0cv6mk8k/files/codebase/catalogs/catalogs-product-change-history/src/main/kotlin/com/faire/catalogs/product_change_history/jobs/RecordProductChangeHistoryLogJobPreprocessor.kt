package com.faire.catalogs.product_change_history.jobs

import com.faire.catalogs.product_change_history.jobs.metrics.JobPreprocessingCounterMetric
import com.faire.catalogs.product_change_history.service.ProductChangeOperationResolver
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Merges multiple [RecordProductChangeHistoryLogJob]s that target the same entity field to reduce the amount
 * of intermediary changes recorded in the same transaction.
 *
 * When multiple jobs are published for the same (entityName, entityId, columnName) combination, this preprocessor
 * merges them into a single job with all data coming from the first published job, except for newValue that comes
 * from the last published job, and changeType which is recomputed from the merged oldValue/newValue pair.
 * A merge whose oldValue and newValue are both null is a net no-op and is dropped, since no change
 * operation is valid for that pair.
 * All jobs except first and last are ignored.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RecordProductChangeHistoryLogJobPreprocessor @Inject constructor() :
    JobsPendingPublishPreprocessor<RecordProductChangeHistoryLogJob> {

    override fun prepublish(
        jobs: List<JobWithDelay<RecordProductChangeHistoryLogJob>>,
    ): List<JobWithDelay<RecordProductChangeHistoryLogJob>> {
        JobPreprocessingCounterMetric.recordInput(count = jobs.size)

        if (jobs.size <= 1) {
            JobPreprocessingCounterMetric.recordOutput(count = jobs.size)
            return jobs
        }

        val groupedJobs = jobs.groupBy { jobWithDelay ->
            Triple(
                jobWithDelay.job.entityName,
                jobWithDelay.job.entityId,
                jobWithDelay.job.columnName,
            )
        }

        val result = groupedJobs.mapNotNull { (_, jobsForField) ->
            if (jobsForField.size == 1) { // No merging needed for single job
                return@mapNotNull jobsForField.first()
            }

            // Jobs are passed in the order they were published and there's no need to sort by changedAt
            val firstJob = jobsForField.first().job
            val lastJob = jobsForField.last().job

            if (firstJob.oldValue == null && lastJob.newValue == null) {
                return@mapNotNull null
            }

            JobWithDelay(
                job = firstJob.copy(
                    newValue = lastJob.newValue,
                    changeType = ProductChangeOperationResolver.resolveChangeOperation(firstJob.oldValue, lastJob.newValue),
                ),
                delay = jobsForField.maxOf { it.delay },
            )
        }

        JobPreprocessingCounterMetric.recordOutput(count = result.size)

        return result
    }
}
