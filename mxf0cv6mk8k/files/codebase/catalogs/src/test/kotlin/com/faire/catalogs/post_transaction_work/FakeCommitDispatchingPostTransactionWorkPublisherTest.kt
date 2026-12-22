package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.TestRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CLAIM_BUCKETS = 4
private const val QUEUE_NAME = "test_queue"
private const val SUBJECT = "subject_1"

@TagProductArea(ProductArea.COCKROACH_DB)
internal class FakeCommitDispatchingPostTransactionWorkPublisherTest {
    private val postCommitTasks = mutableListOf<Runnable>()
    private val session = mockk<WriteSession> {
        every { addPostCommitTask(any<Runnable>()) } answers { postCommitTasks += firstArg<Runnable>() }
    }

    private val handled = mutableListOf<TestRequest>()
    private val shardSpace = PostTransactionWorkShardSpace(claimBuckets = CLAIM_BUCKETS)
    private val publisher = FakeCommitDispatchingPostTransactionWorkPublisher(
        PostTransactionWorkQueueConfig(
            queueName = QUEUE_NAME,
            payloadAdapter = TestRequest.ADAPTER,
            handler = FakePostTransactionWorkHandler { handled += it },
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
            shardSpace = shardSpace,
        ),
    )

    @Test
    fun `publishEntityWork runs the handler only after commit`() {
        val payload = TestRequest(testParameter = "entity")

        publisher.publishEntityWork(
            session = session,
            subject = SUBJECT,
            payload = payload,
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        assertThat(handled).isEmpty()

        commit()

        assertThat(handled.single()).isEqualTo(payload).isNotSameAs(payload)
    }

    @Test
    fun `publishWork runs the handler only after commit`() {
        val payload = TestRequest(testParameter = "unkeyed")

        publisher.publishWork(session = session, payload = payload, origin = TestPostTransactionWorkOrigin.TEST)

        assertThat(handled).isEmpty()

        commit()

        assertThat(handled).containsExactly(payload)
    }

    @Test
    fun `publishEntityWork returns a key in the subject's bucket`() {
        val key = publisher.publishEntityWork(
            session = session,
            subject = SUBJECT,
            payload = TestRequest(testParameter = "entity"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        val sameSubjectKey = publisher.publishEntityWork(
            session = session,
            subject = SUBJECT,
            payload = TestRequest(testParameter = "entity again"),
            origin = TestPostTransactionWorkOrigin.TEST,
        )

        assertThat(key.queueName).isEqualTo(QUEUE_NAME)
        assertThat(key.claimBucket).isEqualTo(shardSpace.bucketForSubject(SUBJECT))
        assertThat(sameSubjectKey.claimBucket).isEqualTo(key.claimBucket)
    }

    @Test
    fun `publishWork returns keys within the queue's buckets`() {
        val keys = (1..20).map { i ->
            publisher.publishWork(
                session = session,
                payload = TestRequest(testParameter = "unkeyed_$i"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        assertThat(keys).allSatisfy { key ->
            assertThat(key.queueName).isEqualTo(QUEUE_NAME)
            assertThat(key.claimBucket).isBetween(0L, CLAIM_BUCKETS - 1L)
        }
    }

    private fun commit() {
        for (task in postCommitTasks) {
            task.run()
        }
    }
}
