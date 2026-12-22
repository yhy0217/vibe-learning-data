package com.faire.core.jobqueue

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantSeverity
import com.faire.persistence.DatabaseType
import com.faire.persistence.Id
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import org.joda.time.DateTime
import java.time.Duration
import java.util.concurrent.ExecutorService
import javax.annotation.concurrent.GuardedBy

private val logger = Logger.getLogger(ProductArea.JOBS)

@OptIn(PersistenceInternal::class)
@Singleton
internal class RealJobTicketMaster @Inject constructor(
    @ForJobTicketDeleter private val deleteExecutor: ExecutorService,
    private val transactor: Transactor,
    private val multiTransactorUtil: MultiTransactorUtil,
    invariantFactory: Invariant.Factory,
) : JobTicketMaster {
    private val invariant = invariantFactory.create(logger)

    @GuardedBy("this")
    private var deleteQueue = mutableListOf<Id<DbJobTicket>>()

    @GuardedBy("this")
    private val deleteQueues = mutableMapOf<DatabaseType, MutableList<Id<DbJobTicket>>>()

    override fun jobTicketsEnabled(): Boolean = true

    override fun createBatch(
        session: WriteSession,
        jobsRunAt: List<DateTime>,
    ): List<JobTicket> {
        val dbJobTickets = DbJobTicket.createBatch(session, jobsRunAt)
        return dbJobTickets.map { dbJobTicket ->
            JobTicket(
                ticket = dbJobTicket.id.toString(),
                shardId = dbJobTicket.shardId,
                runAt = dbJobTicket.runAt,
                databaseType = session.databaseType,
            )
        }
    }

    override fun jobReadyToRun(ticket: JobTicket): Boolean {
        return transactorFor(ticket).callReplicaReadOnly { session ->
            session.createYawnCriteria(DbJobTicketTable) { jobTickets ->
                addEq(jobTickets.id, ticket.ticket.toLong().toId<DbJobTicket>())
            }.exists()
        }
    }

    override fun notReadyRetryDelay(ticket: JobTicket): Duration =
        if (transactorFor(ticket).replicaUsesFollowerReads) Duration.ofSeconds(5) else Duration.ZERO

    @Synchronized
    override fun deleteTicket(ticket: JobTicket) {
        if (ticket.databaseType == null) {
            recordMissingDatabaseType(ticket)
            deleteQueue.add(ticket.ticket.toLong().toId())
            if (deleteQueue.size >= DELETE_FLUSH_SIZE) {
                flushLegacyDeletes()
            }
            return
        }
        val queue = deleteQueues.getOrPut(ticket.databaseType) { mutableListOf() }
        queue.add(ticket.ticket.toLong().toId())
        if (queue.size >= DELETE_FLUSH_SIZE) {
            flushDeletes(ticket.databaseType)
        }
    }

    /*
    Other jobs resolve the transactor based on both sourceDatabaseType and sourceCustomTransactorId.
    Here we only look at the databaseType. We register JobTicket on all transactors and this lookup is separate
    from the actual database where the job is. So, this is correct as long as all Transactors for the same
    databaseType share the same database.

    The problem we'll need to solve if we want to add the custom transactor Id is the limit on message attributes.
    For this job we've reached the limit of 10. So we'll either need to parse the job body before doing this check
    or find a way to pack the information into the existing attribute slots.

    Because we don't currently have custom Transactors of the same databaseType and different target databases, we'll
    leave this as a potential follow-up.
    */
    private fun transactorFor(ticket: JobTicket): Transactor {
        val databaseType = ticket.databaseType
        if (databaseType == null) {
            recordMissingDatabaseType(ticket)
            return transactor
        }
        return multiTransactorUtil.getTransactor(databaseType)
    }

    private fun recordMissingDatabaseType(ticket: JobTicket) {
        invariant.recordInvariantViolationWithKey(
            key = MISSING_DATABASE_TYPE_INVARIANT_KEY,
            message = "Job ticket has no database type; falling back to the default transactor",
            severity = InvariantSeverity.WARN,
            logMetadata = mapOf("ticket" to ticket.ticket),
        )
    }

    @GuardedBy("this")
    private fun flushLegacyDeletes() {
        val ids = deleteQueue
        deleteQueue = mutableListOf()
        deleteExecutor.submit { executeDelete(transactor, ids) }
    }

    @GuardedBy("this")
    private fun flushDeletes(databaseType: DatabaseType) {
        val ids = deleteQueues.remove(databaseType) ?: return
        deleteExecutor.submit { executeDelete(multiTransactorUtil.getTransactor(databaseType), ids) }
    }

    private fun executeDelete(transactor: Transactor, ids: List<Id<DbJobTicket>>) {
        transactor.callPrimary { session ->
            session.hibernateSession()
                .createNativeQuery("DELETE FROM job_tickets WHERE id IN :ids")
                .setParameterList("ids", ids)
                .executeUpdate()
        }
    }

    override fun close() {
        synchronized(this) {
            flushLegacyDeletes()
            deleteQueues.keys.toList().forEach { flushDeletes(it) }
        }
    }

    companion object {
        internal const val MISSING_DATABASE_TYPE_INVARIANT_KEY = "job_ticket.missing_database_type"

        @VisibleForTesting
        /*
        This keeps the DELETE query under the 12KB (16KB for backend) limit for RDS Proxy. Increasing this value will
        cause connection pinning which is an availability risk.
         */
        var DELETE_FLUSH_SIZE = 500
    }
}
