package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.getTimestamp
import com.faire.proto.rfc3339.Timestamp
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import org.joda.time.DateTime
import org.joda.time.format.DateTimeFormatterBuilder

/**
 * Parses a DynamoDB string timestamp into a [Timestamp].
 * Supports both ISO-8601 ("2024-01-15T10:30:00") and space-separated ("2024-01-15 10:30:00.000")
 * formats that may be present in the web bridge DynamoDB tables.
 */
fun DynamoDBItem.parseTimestamp(attributeName: String): Timestamp? {
    return getString(attributeName)?.let {
        DateTime.parse(it, DYNAMO_TIMESTAMP_FORMATTER).getTimestamp()
    }
}

private val DYNAMO_TIMESTAMP_FORMATTER = DateTimeFormatterBuilder()
    .appendPattern("yyyy-MM-dd")
    .appendOptional(
        DateTimeFormatterBuilder().appendLiteral('T').toParser(),
    )
    .appendOptional(
        DateTimeFormatterBuilder().appendLiteral(' ').toParser(),
    )
    .appendPattern("HH:mm:ss")
    .appendOptional(
        DateTimeFormatterBuilder().appendLiteral('.').appendFractionOfSecond(1, 6).toParser(),
    )
    .appendOptional(
        DateTimeFormatterBuilder().appendLiteral('Z').toParser(),
    )
    .toFormatter()
    .withZoneUTC()
