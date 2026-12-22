package com.faire.core.jobqueue

import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DatabaseType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue

@TagProductArea(ProductArea.JOBS)
internal class JobTicketTest {
    @Test
    fun `getMetadata includes TICKET_DATABASE_TYPE when databaseType is non-null`() {
        val ticket = JobTicket(
            ticket = "123",
            shardId = 0L,
            runAt = null,
            databaseType = DatabaseType.MYSQL,
        )
        val metadata = ticket.getMetadata()

        assertThat(metadata).containsEntry(JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME, "MYSQL")
        assertThat(metadata).containsEntry(JOB_TICKET_ATTRIBUTE_NAME, "123")
    }

    @Test
    fun `getMetadata omits TICKET_DATABASE_TYPE when databaseType is null`() {
        val ticket = JobTicket(
            ticket = "123",
            shardId = 0L,
            runAt = null,
            databaseType = null,
        )
        val metadata = ticket.getMetadata()

        assertThat(metadata).doesNotContainKey(JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME)
        assertThat(metadata).containsEntry(JOB_TICKET_ATTRIBUTE_NAME, "123")
    }

    @Test
    fun `fromMetadata round-trips a ticket with valid databaseType`() {
        val original = JobTicket(
            ticket = "456",
            shardId = 7L,
            runAt = null,
            databaseType = DatabaseType.CRDB,
        )
        val messageAttributes = original.getMetadata().mapValues { (_, v) -> stringAttribute(v) }

        val parsed = JobTicket.fromMetadata(messageAttributes)

        assertThat(parsed).isNotNull()
        assertThat(parsed!!.ticket).isEqualTo("456")
        assertThat(parsed.shardId).isEqualTo(7L)
        assertThat(parsed.databaseType).isEqualTo(DatabaseType.CRDB)
    }

    @Test
    fun `fromMetadata returns null when no TICKET attribute is present`() {
        val messageAttributes = mapOf<String, MessageAttributeValue>()

        val parsed = JobTicket.fromMetadata(messageAttributes)

        assertThat(parsed).isNull()
    }

    @Test
    fun `fromMetadata with absent TICKET_DATABASE_TYPE attribute produces null databaseType`() {
        val messageAttributes = mapOf(
            JOB_TICKET_ATTRIBUTE_NAME to stringAttribute("789"),
        )

        val parsed = JobTicket.fromMetadata(messageAttributes)

        assertThat(parsed).isNotNull()
        assertThat(parsed!!.databaseType).isNull()
    }

    @Test
    fun `fromMetadata with empty TICKET_DATABASE_TYPE throws IllegalArgumentException`() {
        val messageAttributes = mapOf(
            JOB_TICKET_ATTRIBUTE_NAME to stringAttribute("100"),
            JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME to stringAttribute(""),
        )

        assertThatThrownBy { JobTicket.fromMetadata(messageAttributes) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("empty")
    }

    @Test
    fun `fromMetadata with unknown enum value throws IllegalArgumentException`() {
        val messageAttributes = mapOf(
            JOB_TICKET_ATTRIBUTE_NAME to stringAttribute("200"),
            JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME to stringAttribute("NOTADB"),
        )

        assertThatThrownBy { JobTicket.fromMetadata(messageAttributes) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("NOTADB")
    }

    @Test
    fun `fromMetadata round-trips MYSQL databaseType`() {
        val original = JobTicket(
            ticket = "500",
            shardId = null,
            runAt = null,
            databaseType = DatabaseType.MYSQL,
        )
        val messageAttributes = original.getMetadata().mapValues { (_, v) -> stringAttribute(v) }

        val parsed = JobTicket.fromMetadata(messageAttributes)

        assertThat(parsed!!.databaseType).isEqualTo(DatabaseType.MYSQL)
    }

    private fun stringAttribute(value: String): MessageAttributeValue =
        MessageAttributeValue.builder()
            .dataType("String")
            .stringValue(value)
            .build()
}
