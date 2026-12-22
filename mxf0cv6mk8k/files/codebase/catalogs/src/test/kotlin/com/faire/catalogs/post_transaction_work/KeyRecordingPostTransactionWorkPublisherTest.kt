package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.TestRequest
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val QUEUE_NAME = "product_reindex"
private const val SUBJECT = "product_token_123"
private const val ENTITY_PAYLOAD = "reindex-product"
private const val WORK_PAYLOAD = "maintenance-run"

@TagProductArea(ProductArea.COCKROACH_DB)
internal class KeyRecordingPostTransactionWorkPublisherTest {
    private val store = FakePostTransactionWorkStore()
    private val publisher = KeyRecordingPostTransactionWorkPublisher(
        FakePostTransactionWorkPublisher<TestRequest>(queueName = QUEUE_NAME, store = store),
    )

    @Test
    fun `records the keys returned by both publish methods in call order`() {
        val entityKey = publisher.publishEntityWork(
            session = mockk<WriteSession>(),
            subject = SUBJECT,
            payload = TestRequest(testParameter = ENTITY_PAYLOAD),
            origin = TestPostTransactionWorkOrigin.TEST,
        )
        val workKey = publisher.publishWork(
            session = mockk<WriteSession>(),
            payload = TestRequest(testParameter = WORK_PAYLOAD),
            origin = TestPostTransactionWorkOrigin.OTHER_TEST,
        )

        assertThat(publisher.keys).containsExactly(entityKey, workKey)
        PostTransactionWorkStoreTester(store).assertWork(workKey) { hasNoSubject() }
    }
}
