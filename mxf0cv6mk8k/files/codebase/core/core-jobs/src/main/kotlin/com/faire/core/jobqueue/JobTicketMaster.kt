package com.faire.core.jobqueue

import com.faire.persistence.WriteSession
import org.joda.time.DateTime
import java.time.Duration

internal interface JobTicketMaster : AutoCloseable {
    fun jobTicketsEnabled(): Boolean

    /**
     * Batch create and persist tickets, returning the tickets in order of [jobsRunAt].
     */
    fun createBatch(session: WriteSession, jobsRunAt: List<DateTime>): List<JobTicket>

    /** Check if the ticket is ready to run, i.e. the transaction that published the job has committed. */
    fun jobReadyToRun(ticket: JobTicket): Boolean

    /**
     * Minimum delay before retrying a not-ready ticket check, accounting for replica lag (e.g. CRDB follower reads).
     * The delay depends on the replica the ticket is actually validated against, which is determined by
     * `ticket.databaseType` (the source DB the publishing transaction committed to).
     */
    fun notReadyRetryDelay(ticket: JobTicket): Duration = Duration.ZERO

    fun deleteTicket(ticket: JobTicket)
}
