package com.faire.core.jobqueue

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DatabaseType
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.JOBS)

private const val BATCH_SIZE = 500
private const val MAX_BATCHES_PER_RUN = 20

/**
 * Deletes all job tickets that are older than [JOB_TICKET_EXPIRY].
 */
@OptIn(PersistenceInternal::class)
@Singleton
@TagProductArea(ProductArea.JOBS)
internal class JobTicketDeleterTask @Inject constructor(
    private val clock: Clock,
    private val multiTransactorUtil: MultiTransactorUtil,
) : Task {
    override fun doWork() {
        // Calculate the maximum ID for expired records using the ID encoding.
        // IDs are encoded with timestamp in high bits and random value in low bits.
        // This allows us to delete by primary key range instead of scanning the secondary index,
        // avoiding timestamp cache conflicts with concurrent inserts.
        val cutoffTime = clock.currentDateTime().minus(JOB_TICKET_EXPIRY.toMillis())
        val maxExpiredId = DbJobTicket.dateTimeToMinId(cutoffTime)

        val failedDatabaseTypes = mutableListOf<DatabaseType>()
        multiTransactorUtil.getAllTransactors().forEach { (dbType, transactor) ->
            try {
                deleteExpiredIn(transactor, dbType, maxExpiredId)
            } catch (e: Exception) {
                logger.error(
                    e,
                    "Failed to delete expired job tickets",
                    mapOf("databaseType" to dbType.name),
                )
                failedDatabaseTypes += dbType
            }
        }
        if (failedDatabaseTypes.isNotEmpty()) {
            logger.error(
                "Job ticket cleanup failed",
                mapOf("failedDatabaseTypes" to failedDatabaseTypes.map { it.name }),
            )
        }
    }

    private fun deleteExpiredIn(transactor: Transactor, dbType: DatabaseType, maxExpiredId: Long) {
        var totalDeleted = 0
        var batchCount = 0

        // Process expired job tickets in small batches to avoid long-running transactions.
        while (batchCount < MAX_BATCHES_PER_RUN) {
            val deletedInBatch = transactor.callPrimary { session ->
                @Suppress("DoNotUseNativeQueries")
                val deleted = session.hibernateSession()
                    .createNativeQuery("DELETE FROM job_tickets WHERE id < :maxExpiredId LIMIT :batchSize")
                    .setParameter("maxExpiredId", maxExpiredId)
                    .setParameter("batchSize", BATCH_SIZE)
                    .executeUpdate()

                if (deleted > 0) {
                    logger.info(
                        "Deleted batch of expired job tickets",
                        mapOf("databaseType" to dbType.name, "batchSize" to deleted, "batchNumber" to (batchCount + 1)),
                    )
                }

                deleted
            }

            totalDeleted += deletedInBatch
            batchCount++

            // If we deleted fewer than the batch size, we've processed all expired records.
            if (deletedInBatch < BATCH_SIZE) {
                break
            }
        }

        if (totalDeleted > 0) {
            logger.info(
                "Completed job ticket deletion",
                mapOf("databaseType" to dbType.name, "totalDeleted" to totalDeleted, "batches" to batchCount),
            )
        }
    }

    companion object {
        // SQS jobs and deadlettered jobs can be kept a maximum of 14 days,
        // so tickets can be safely deleted.
        internal val JOB_TICKET_EXPIRY = Duration.ofDays(14)
    }
}
