package com.faire.core.jobqueue

import com.faire.common.TokenCharGenerators
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import org.joda.time.DateTime

internal class NoopJobTicketMaster @Inject constructor() : JobTicketMaster {
    override fun jobTicketsEnabled(): Boolean = false

    override fun createBatch(
        session: WriteSession,
        jobsRunAt: List<DateTime>,
    ): List<JobTicket> {
        return jobsRunAt.map { jobToRunAt ->
            JobTicket(
                ticket = TokenCharGenerators.SECURE.generate(),
                shardId = 1,
                runAt = jobToRunAt,
                databaseType = session.databaseType,
            )
        }
    }

    override fun jobReadyToRun(ticket: JobTicket): Boolean {
        return true
    }

    override fun deleteTicket(ticket: JobTicket) {
    }

    override fun close() {
    }
}
