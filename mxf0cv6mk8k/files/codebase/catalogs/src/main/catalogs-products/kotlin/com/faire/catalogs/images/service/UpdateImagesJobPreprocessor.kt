package com.faire.catalogs.images.service

import com.faire.catalogs.images.UpdateImagesJob
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Limit how many records are updated per job so that publishing ratelimits aren't triggered.
 */
private const val MAX_RECORDS_PER_JOB = 50

/**
 * Batch UpdateImagesJob before publishing so that we
 *  - reduce the number of jobs by grouping the updates
 *  - only send the last update per image per transaction
 */
@Singleton
internal class UpdateImagesJobPreprocessor @Inject constructor() : JobsPendingPublishPreprocessor<UpdateImagesJob> {
    override fun prepublish(jobs: List<JobWithDelay<UpdateImagesJob>>): List<JobWithDelay<UpdateImagesJob>> {
        return jobs.asSequence()
            .flatMap { it.job.updates }
            .groupBy { it.imageToken }
            .values
            .asSequence()
            .map { updates -> updates.last() }
            .chunked(MAX_RECORDS_PER_JOB)
            .map { imageUpdates ->
                JobWithDelay(
                    job = UpdateImagesJob(imageUpdates),
                    delay = Duration.ZERO,
                )
            }
            .toList()
    }
}
