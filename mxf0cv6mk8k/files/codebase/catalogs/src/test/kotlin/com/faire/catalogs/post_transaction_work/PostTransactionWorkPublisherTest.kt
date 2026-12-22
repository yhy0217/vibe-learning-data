package com.faire.catalogs.post_transaction_work

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.TestRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

private val UNUSED_SESSION: WriteSession = Proxy.newProxyInstance(
    WriteSession::class.java.classLoader,
    arrayOf(WriteSession::class.java),
) { _, method, _ ->
    throw UnsupportedOperationException(
        "FakePostTransactionWorkPublisher should not use the WriteSession: ${method.name}",
    )
} as WriteSession

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkPublisherTest {
    private lateinit var store: FakePostTransactionWorkStore
    private lateinit var tester: PostTransactionWorkStoreTester
    private lateinit var publisher: FakePostTransactionWorkPublisher<TestRequest>

    @BeforeEach
    fun setUp() {
        store = FakePostTransactionWorkStore()
        tester = PostTransactionWorkStoreTester(store)
        publisher = FakePostTransactionWorkPublisher(
            queueName = "product_reindex",
            store = store,
        )
    }

    @Test
    fun `publishEntityWork records work with subject and origin`() {
        val payload = TestRequest(testParameter = "reindex-product")

        val key = publisher.publishEntityWork(
            session = UNUSED_SESSION,
            subject = "product_token_123",
            payload = payload,
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        tester.assertWork(key) {
            hasQueueName("product_reindex")
            hasSubject("product_token_123")
            hasOrigin(TestPostTransactionWorkOrigin.TEST)
            hasPayloadProto(payload)
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `publishWork records work without subject`() {
        val payload = TestRequest(testParameter = "maintenance-run")

        val key = publisher.publishWork(
            session = UNUSED_SESSION,
            payload = payload,
            origin = TestPostTransactionWorkOrigin.OTHER_TEST,
        )

        tester.assertWork(key) {
            hasQueueName("product_reindex")
            hasNoSubject()
            hasOrigin(TestPostTransactionWorkOrigin.OTHER_TEST)
            hasPayloadProto(payload)
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `publishEntityWork assigns bucket deterministically from subject`() {
        val key1 = publisher.publishEntityWork(
            session = UNUSED_SESSION,
            subject = "product_token_123",
            payload = TestRequest(testParameter = "first"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )
        val key2 = publisher.publishEntityWork(
            session = UNUSED_SESSION,
            subject = "product_token_123",
            payload = TestRequest(testParameter = "second"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        assertThat(key1.claimBucket).isEqualTo(key2.claimBucket)
    }

    @Test
    fun `publishEntityWork assigns bucket within configured range`() {
        val smallBucketPublisher = FakePostTransactionWorkPublisher<TestRequest>(
            queueName = "test_queue",
            claimBuckets = 4,
            store = store,
        )

        val buckets = (1..100).mapToSet { i ->
            smallBucketPublisher.publishEntityWork(
                session = UNUSED_SESSION,
                subject = "subject_$i",
                payload = TestRequest(testParameter = "test_$i"),
                origin = TestPostTransactionWorkOrigin.TEST,
            ).claimBucket
        }

        assertThat(buckets).allMatch { it in 0L until 4L }
    }

    @Test
    fun `fake publisher records what was published for downstream assertions`() {
        val payload = TestRequest(testParameter = "reindex-product")

        val key = publisher.publishEntityWork(
            session = UNUSED_SESSION,
            subject = "product_token_123",
            payload = payload,
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        assertThat(publisher.published).hasSize(1)
        val published = publisher.published.single()
        assertThat(published.key).isEqualTo(key)
        assertThat(published.subject).isEqualTo("product_token_123")
        assertThat(published.origin).isEqualTo(TestPostTransactionWorkOrigin.TEST)
    }

    @Test
    fun `published list returns a defensive copy`() {
        publisher.publishWork(
            session = UNUSED_SESSION,
            payload = TestRequest(testParameter = "first"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        val snapshot = publisher.published
        publisher.publishWork(
            session = UNUSED_SESSION,
            payload = TestRequest(testParameter = "second"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        assertThat(snapshot).hasSize(1)
        assertThat(publisher.published).hasSize(2)
    }
}
