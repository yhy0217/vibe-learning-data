package com.faire.core.jobqueue

import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import java.security.SecureRandom
import java.sql.PreparedStatement
import java.sql.Timestamp
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table

@Entity(name = "job_tickets")
@Table(name = "job_tickets")
@Immutable
@YawnEntity
internal class DbJobTicket : DbEntity {
    @Column
    var shardId: Long = 0
        protected set

    @Column
    lateinit var runAt: DateTime
        protected set

    /**
     * This id is not auto incremented, it is a combination of the run_at and a random value.
     * Encoding:
     * high bits: (30-64)
     *   run_at in unix time seconds, to keep it sorted by time on disk for faster deletes
     * low bits: (0-30)
     *   random value, to avoid collisions. allows publishing 2^30 future jobs at the same instant
     */
    @javax.persistence.Id
    override lateinit var id: Id<DbJobTicket>
        protected set

    companion object {
        private const val TIMESTAMP_SHIFT_BITS = 30

        private fun dateTimeToMinId(unixTimeSeconds: Long): Long = ((unixTimeSeconds) shl TIMESTAMP_SHIFT_BITS)

        /**
         * Converts a DateTime to the minimum possible ID for that timestamp.
         * This is useful for range queries that delete all records before a certain time.
         *
         * @param dateTime The timestamp to convert
         * @return The minimum ID for records at or after this timestamp (all random bits set to 0)
         */
        internal fun dateTimeToMinId(dateTime: DateTime): Long {
            val unixTimeSeconds = dateTime.millis / 1000
            return dateTimeToMinId(unixTimeSeconds)
        }

        /**
         * Extracts the timestamp portion of a job ticket ID.
         * Note: This returns the timestamp encoded in the ID, which may differ slightly from
         * the run_at column due to the random bits and timestamp precision.
         *
         * @param id The job ticket ID
         * @return The unix timestamp in seconds encoded in the ID
         */
        internal fun extractTimestampSeconds(id: Long): Long {
            return id shr TIMESTAMP_SHIFT_BITS
        }

        /**
         * Generates a job ticket ID for the given timestamp.
         *
         * A Long has 64 bits total. The ID encoding uses:
         * - High 34 bits (bits 30-63): Unix timestamp in seconds
         * - Low 30 bits (bits 0-29): Random value for uniqueness
         *
         * This allows 2^30 (~1 billion) unique IDs per second while maintaining time-based ordering.
         *
         * @param runAt The timestamp for the job ticket
         * @return A unique ID encoded with the timestamp
         */
        internal fun generateId(runAt: DateTime): Long {
            return dateTimeToMinId(runAt) or secureRandom.nextLong(BOUND)
        }

        fun createBatch(
            session: WriteSession,
            jobsRunAt: List<DateTime>,
        ): List<DbJobTicket> {
            if (jobsRunAt.isEmpty()) return listOf()

            val jobTickets = ArrayList<DbJobTicket>(jobsRunAt.size)

            session.doWork { connection ->
                // We must insert with manual SQL to support publishing jobs inside of a Hibernate event listener.
                // Otherwise it will cause a concurrent modification in Hibernate's internal state.
                connection.prepareStatement(INSERT_STATEMENT_SQL).use { statement ->
                    for ((idx, runAt) in jobsRunAt.withIndex()) {
                        jobTickets.add(idx, insertJobTicket(statement, runAt))
                        statement.addBatch()
                    }
                    statement.executeBatch()
                }
            }

            return jobTickets
        }

        private fun insertJobTicket(
            preparedStatement: PreparedStatement,
            runAt: DateTime,
        ): DbJobTicket {
            val jobTicket = DbJobTicket()
            jobTicket.shardId = 0
            jobTicket.runAt = runAt

            jobTicket.id = generateId(runAt).toId()
            preparedStatement.setLong(1, jobTicket.id.longValue())
            preparedStatement.setLong(2, jobTicket.shardId)
            preparedStatement.setTimestamp(3, Timestamp(jobTicket.runAt.millis))

            return jobTicket
        }

        private val secureRandom = SecureRandom()

        private const val BOUND = (1L shl TIMESTAMP_SHIFT_BITS)

        private const val INSERT_STATEMENT_SQL = "INSERT INTO job_tickets (id, shard_id, run_at) VALUES (?, ?, ?)"
    }
}
