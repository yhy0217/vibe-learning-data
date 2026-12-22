package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkPayloadTest {
    @Test
    fun `copies source bytes when created`() {
        val sourceBytes = "original".toByteArray()

        val payload = PostTransactionWorkPayload.of(sourceBytes)
        sourceBytes.fill(0)

        assertThat(payload.toByteArray().decodeToString())
            .describedAs("Payload should keep the bytes captured at creation time")
            .isEqualTo("original")
    }

    @Test
    fun `returns defensive copies of stored bytes`() {
        val payload = PostTransactionWorkPayload.of("original".toByteArray())

        val returnedBytes = payload.toByteArray()
        returnedBytes.fill(0)

        assertThat(payload.toByteArray().decodeToString())
            .describedAs("Mutating bytes returned by toByteArray should not mutate the payload")
            .isEqualTo("original")
    }

    @Test
    fun `compares payloads by byte content`() {
        val payload = PostTransactionWorkPayload.of(byteArrayOf(1, 2, 3))
        val equalPayload = PostTransactionWorkPayload.of(byteArrayOf(1, 2, 3))
        val differentPayload = PostTransactionWorkPayload.of(byteArrayOf(1, 2, 4))

        assertThat(payload)
            .describedAs("Payload equality should use byte content instead of ByteArray reference identity")
            .isEqualTo(equalPayload)
        assertThat(payload.hashCode())
            .describedAs("Equal payloads should have equal hash codes so map/set usage is safe")
            .isEqualTo(equalPayload.hashCode())
        assertThat(payload)
            .describedAs("Different byte content should not compare equal")
            .isNotEqualTo(differentPayload)
    }

    @Test
    fun `toString reports size without raw payload bytes`() {
        val payload = PostTransactionWorkPayload.of("payload".toByteArray())

        assertThat(payload.toString())
            .describedAs("Payload logging should expose size but not raw payload contents")
            .isEqualTo("PostTransactionWorkPayload(size=7)")
    }
}
