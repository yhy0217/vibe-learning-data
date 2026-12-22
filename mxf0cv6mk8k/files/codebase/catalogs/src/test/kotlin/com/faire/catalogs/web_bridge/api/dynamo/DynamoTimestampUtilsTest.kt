package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBItemImpl
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class DynamoTimestampUtilsTest {

    @Test
    fun `parseTimestamp parses ISO-8601 format with T separator`() {
        val item = createItem(mapOf("ts" to "2024-01-15T10:30:00"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNotNull()
        assertThat(result!!.seconds).isEqualTo(1705314600)
    }

    @Test
    fun `parseTimestamp parses space-separated format`() {
        val item = createItem(mapOf("ts" to "2024-01-15 10:30:00"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNotNull()
        assertThat(result!!.seconds).isEqualTo(1705314600)
    }

    @Test
    fun `parseTimestamp parses space-separated format with milliseconds`() {
        val item = createItem(mapOf("ts" to "2024-01-15 10:30:00.123"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNotNull()
        assertThat(result!!.seconds).isEqualTo(1705314600)
    }

    @Test
    fun `parseTimestamp parses ISO-8601 format with T separator and milliseconds`() {
        val item = createItem(mapOf("ts" to "2024-01-15T10:30:00.123"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNotNull()
        assertThat(result!!.seconds).isEqualTo(1705314600)
    }

    @Test
    fun `parseTimestamp parses ISO-8601 format with T separator and microseconds`() {
        val item = createItem(mapOf("ts" to "2024-01-15T10:30:00.123456"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNotNull()
        assertThat(result!!.seconds).isEqualTo(1705314600)
    }

    @Test
    fun `parseTimestamp returns null for missing attribute`() {
        val item = createItem(mapOf("other" to "value"))

        val result = item.parseTimestamp("ts")

        assertThat(result).isNull()
    }

    private fun createItem(attributes: Map<String, Any?>): DynamoDBItemImpl = DynamoDBItemImpl(
        primaryKey = DynamoDBKey(partition = "pk" to "pk_value"),
        item = mapOf("pk" to "pk_value") + attributes,
    )
}
