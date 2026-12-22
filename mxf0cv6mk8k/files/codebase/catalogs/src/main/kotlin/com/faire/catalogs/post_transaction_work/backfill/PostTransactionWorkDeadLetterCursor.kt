package com.faire.catalogs.post_transaction_work.backfill

import com.faire.catalogs.post_transaction_work.PostTransactionWorkDeadLetterKey
import okio.Buffer
import okio.ByteString
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.util.UUID

/**
 * Encodes a dead-letter (createdAt, workId) key as an opaque Backfila cursor and back.
 *
 * createdAt is stored as UTC epoch millis -- the row's `TIMESTAMPTZ(3)` precision -- so the cursor round-trips exactly.
 * All three components are written as big-endian longs, which keeps the byte ordering consistent with the
 * (created_at, work_id) sort order the store scans by.
 */
internal object PostTransactionWorkDeadLetterCursor {
    fun encode(key: PostTransactionWorkDeadLetterKey): ByteString {
        return Buffer()
            .writeLong(key.createdAt.millis)
            .writeLong(key.workId.mostSignificantBits)
            .writeLong(key.workId.leastSignificantBits)
            .readByteString()
    }

    fun decode(bytes: ByteString): PostTransactionWorkDeadLetterKey {
        val buffer = Buffer().write(bytes)
        val createdAtMillis = buffer.readLong()
        val mostSignificantBits = buffer.readLong()
        val leastSignificantBits = buffer.readLong()
        return PostTransactionWorkDeadLetterKey(
            createdAt = DateTime(createdAtMillis, DateTimeZone.UTC),
            workId = UUID(mostSignificantBits, leastSignificantBits),
        )
    }
}
