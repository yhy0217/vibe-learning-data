package com.faire.core.jobqueue

import com.faire.common.DateTimes
import com.faire.common.filterNotNullValues
import com.faire.common.toExtendedIso8601
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_RUNAT_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_SHARD_ATTRIBUTE_NAME
import com.faire.core.observability.invariant.Invariant
import com.faire.persistence.DatabaseType
import org.joda.time.DateTime
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue

internal data class JobTicket(
    val ticket: String,
    val shardId: Long?,
    val runAt: DateTime?,
    val databaseType: DatabaseType?,
) {
    fun getMetadata(): Map<String, String> {
        return mapOf(
            JOB_TICKET_ATTRIBUTE_NAME to ticket,
            JOB_TICKET_SHARD_ATTRIBUTE_NAME to shardId?.toString(),
            JOB_TICKET_RUNAT_ATTRIBUTE_NAME to runAt?.toExtendedIso8601(),
            JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME to databaseType?.name,
        ).filterNotNullValues()
    }

    companion object {
        /**
         * Reads a [JobTicket] from SQS message attributes. Returns null when no `TICKET` attribute
         * is present (non-ticketed message). Throws [IllegalArgumentException] when the
         * `TICKET_DATABASE_TYPE` attribute is present but empty or not a known [DatabaseType] enum
         * constant. In both throw cases the [invariant] is recorded so the o11y signal is captured
         * even though the consumer aborts the job.
         */
        fun fromMetadata(
            messageAttributes: Map<String, MessageAttributeValue>,
            invariant: Invariant? = null,
        ): JobTicket? {
            val ticketId = messageAttributes[JOB_TICKET_ATTRIBUTE_NAME]?.stringValue() ?: return null
            return JobTicket(
                ticket = ticketId,
                shardId = messageAttributes[JOB_TICKET_SHARD_ATTRIBUTE_NAME]?.stringValue()?.toLongOrNull(),
                runAt = messageAttributes[JOB_TICKET_RUNAT_ATTRIBUTE_NAME]?.stringValue()?.let {
                    DateTimes.parseIso8601DateTime(it)
                },
                databaseType = parseDatabaseType(messageAttributes, invariant),
            )
        }

        private fun parseDatabaseType(
            messageAttributes: Map<String, MessageAttributeValue>,
            invariant: Invariant?,
        ): DatabaseType? {
            val value = messageAttributes[JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME]?.stringValue()
                ?: return null
            if (value.isEmpty()) {
                invariant?.recordInvariantViolationWithKey(
                    "job_ticket.empty_database_type",
                    "$JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME attribute is present but empty",
                )
                throw IllegalArgumentException(
                    "$JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME attribute is present but empty",
                )
            }
            return DatabaseType.entries.find { it.name == value }
                ?: run {
                    invariant?.recordInvariantViolationWithKey(
                        "job_ticket.unknown_database_type",
                        "Unknown $JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME value: $value",
                    )
                    throw IllegalArgumentException(
                        "Unknown $JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME value '$value'; " +
                            "known: ${DatabaseType.entries.map { it.name }}",
                    )
                }
        }
    }
}
