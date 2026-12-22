package com.faire.core.event

import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobWithDelay
import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DatabaseSourcedJobsPreprocessor
import com.faire.persistence.DatabaseType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Limit how many records are updated per job so that publishing ratelimits aren't triggered.
 */
private const val MAX_RECORDS_PER_JOB = 100

/**
 * Combines entity change event jobs into one job per class and removes duplicate ids.
 */
@Singleton
internal class EntityChangedEventJobPreprocessor @Inject constructor() :
    DatabaseSourcedJobsPreprocessor<EntityChangedEventJob>() {
    override fun prepublishForDatabase(
        databaseType: DatabaseType?,
        customTransactorId: CustomTransactorId?,
        jobs: List<JobWithDelay<EntityChangedEventJob>>,
    ): List<JobWithDelay<EntityChangedEventJob>> {
        return jobs
            .groupBy { it.job.entityTableName }
            .flatMap { (tableName, jobsForClass) ->
                jobsForClass.chunked(MAX_RECORDS_PER_JOB).map { chunk ->
                    // This isn't quite right because we actually only care when the transaction is committed, but for the
                    // purposes of alerting when the queue is backed up it's fine.
                    val maxEntityChangedAt = jobsForClass.maxOf { it.job.entityChangedAt }

                    JobWithDelay(
                        job = EntityChangedEventJob(
                            entityDescriptors = computeDescriptorsToPublish(chunk),
                            entityTableName = tableName,
                            entityChangedAt = maxEntityChangedAt,
                            sourceDatabaseType = databaseType,
                            sourceCustomTransactorId = customTransactorId,
                        ),
                        delay = Duration.ZERO,
                    )
                }
            }
    }

    private fun computeDescriptorsToPublish(jobs: List<JobWithDelay<EntityChangedEventJob>>): Set<EntityDescriptor> {
        return jobs.asSequence()
            .flatMap { it.job.entityDescriptors }
            .groupBy { it.serializedPrimaryKey }
            .values
            .mapToSet { descriptorsGroupedByKey -> descriptorsGroupedByKey.maxBy { it.version } }
    }
}
