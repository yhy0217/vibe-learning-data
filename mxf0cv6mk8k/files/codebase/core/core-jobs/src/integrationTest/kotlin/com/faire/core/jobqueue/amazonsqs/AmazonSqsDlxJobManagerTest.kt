package com.faire.core.jobqueue.amazonsqs

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.common.DateTimes
import com.faire.common.fromJsonSafe
import com.faire.common.registerTypeAdapter
import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.gson.adapters.InstantISO8601TypeAdapter
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import software.amazon.awssdk.services.sqs.model.SendMessageRequest
import java.time.Instant

private const val QUEUE_URL = "test_url"

private const val DEAD_LETTER_QUEUE_URL = "test_dlq_url"

private const val MESSAGE_BODY = """{"moo":"one"}"""

private data class DataTestJob(
    val moo: String,
    val date: DateTime? = null,
) : TestJob()

private val TEST_DATA_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "test",
    jobClass = DataTestJob::class.java,
    handlerClass = TestJobHandler::class.java,
    messageDelayMillis = 1L,
    maxAttempts = 3,
    maximumAgeOfOldestJobSeconds = 100,
)

private data class InstantTestJob(
    val moo: String,
    val requestedAt: Instant,
) : TestJob()

private val TEST_INSTANT_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "test",
    jobClass = InstantTestJob::class.java,
    handlerClass = TestJobHandler::class.java,
    messageDelayMillis = 1L,
    maxAttempts = 3,
    maximumAgeOfOldestJobSeconds = 100,
)

@TagProductArea(ProductArea.JOBS)
@DisableInjectorCache
internal class AmazonSqsDlxJobManagerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule()

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var inMemoryAmazonSqs: InMemoryAmazonSqs

    private val gson: Gson by lazy {
        GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .registerTypeAdapter(DateTimeTypeAdapter())
            .registerTypeAdapter(InstantISO8601TypeAdapter())
            .create()
    }

    @Test
    fun scan() {
        val jobs = listOf(
            DataTestJob(
                moo = "one",
            ),
            DataTestJob(
                moo = "two",
            ),
            DataTestJob(
                moo = "three",
                date = DateTimes.parseIso8601DateTime("2023-01-10T17:00:26.713Z"),
            ),
        )

        for (job in jobs) {
            inMemoryAmazonSqs.sendMessage("test_dlq", gson.toJson(job))
        }

        val jobConfig = TEST_DATA_JOB_CONFIG.apply {
            queueUrl = "test"
            deadLetterQueueUrl = "test_dlq"
        }
        val amazonDlxJobManager = AmazonSqsDlxJobManager(
            mutableMapOf(DataTestJob::class.java to jobConfig),
            gson,
            inMemoryAmazonSqs,
        )

        val result = amazonDlxJobManager.scan("test_dlq", mapOf())
        val resultJobs = gson.fromJsonSafe<List<DataTestJob>>(result)
        assertThat(resultJobs).containsExactlyInAnyOrderElementsOf(jobs)

        assertThat(inMemoryJobs.receivedMessagesForQueue("test_dlq")).hasSize(3)

        amazonDlxJobManager.reenqueue(queue = "test_dlq", rawJobs = result, userName = "username")

        assertThat(inMemoryJobs.pendingMessagesForQueue("test_dlq")).isEmpty()

        assertThat(inMemoryJobs.pendingMessagesForQueue("test").map { gson.fromJsonSafe<DataTestJob>(it.message.body()) })
            .containsExactlyInAnyOrderElementsOf(jobs)
    }

    @Test
    fun `scan and reenqueue a job with a java time Instant field`() {
        val job = InstantTestJob(
            moo = "one",
            requestedAt = Instant.parse("2023-01-10T17:00:26.713Z"),
        )
        inMemoryAmazonSqs.sendMessage("test_dlq", gson.toJson(job))

        val jobConfig = TEST_INSTANT_JOB_CONFIG.apply {
            queueUrl = "test"
            deadLetterQueueUrl = "test_dlq"
        }
        val amazonDlxJobManager = AmazonSqsDlxJobManager(
            mutableMapOf(InstantTestJob::class.java to jobConfig),
            gson,
            inMemoryAmazonSqs,
        )

        val result = amazonDlxJobManager.scan("test_dlq", mapOf())
        assertThat(result).contains(""""requestedAt":"2023-01-10T17:00:26.713Z"""")

        amazonDlxJobManager.reenqueue(queue = "test_dlq", rawJobs = result, userName = "username")

        assertThat(
            inMemoryJobs.pendingMessagesForQueue("test").map { gson.fromJsonSafe<InstantTestJob>(it.message.body()) },
        ).containsExactly(job)
    }

    @Test
    fun `scan with regex`() {
        val jobs = listOf(
            DataTestJob(
                moo = "one",
            ),
            DataTestJob(
                moo = "two",
            ),
        )

        for (job in jobs) {
            inMemoryAmazonSqs.sendMessage("test_dlq", gson.toJson(job))
        }

        val jobConfig = TEST_DATA_JOB_CONFIG.apply {
            queueUrl = "test"
            deadLetterQueueUrl = "test_dlq"
        }
        val amazonDlxJobManager = AmazonSqsDlxJobManager(
            mutableMapOf(DataTestJob::class.java to jobConfig),
            gson,
            inMemoryAmazonSqs,
        )

        assertThat(gson.fromJsonSafe<List<DataTestJob>>(amazonDlxJobManager.scan("test_dlq", mapOf("moo" to "o.*"))))
            .singleElement()
            .isEqualTo(jobs[0])
    }

    @Test
    fun `scan on nested field`() {
        inMemoryAmazonSqs.sendMessage("test_dlq", """{"x":5,"s":"one", "some_inner_thing": { "id": 234 } }""")
        inMemoryAmazonSqs.sendMessage("test_dlq", """{"x":5,"s":"two","camel_case":"moo"}""")
        inMemoryAmazonSqs.sendMessage("test_dlq", """{"x":5,"s":"th3", "some_inner_thing": { "id": 432 } }""")
        val jobConfig = TEST_JOB_CONFIG.apply {
            queueUrl = "test"
            deadLetterQueueUrl = "test_dlq"
        }
        val amazonDlxJobManager = AmazonSqsDlxJobManager(
            mutableMapOf(TestJob::class.java to jobConfig),
            GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .registerTypeAdapter(DateTimeTypeAdapter())
                .create(),
            inMemoryAmazonSqs,
        )
        assertThat(amazonDlxJobManager.scan("test_dlq", mapOf("someInnerThing.id" to "234")))
            .contains(""""x":5,"s":"one","someInnerThing":{"id":234},"camelCase":""""")
            .doesNotContain("two", "th3")
    }

    @Test
    fun `counts a dead-letter queue's visible, received and delayed messages by its live queue name`() {
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)
        receiveOneMessage(DEAD_LETTER_QUEUE_URL)
        sendDelayedMessage(DEAD_LETTER_QUEUE_URL)
        inMemoryAmazonSqs.sendMessage(QUEUE_URL, MESSAGE_BODY)

        assertThat(dlxJobManager().approximateDeadLetterCount("test")).isEqualTo(3)
    }

    @Test
    fun `counts only a live queue's visible messages as its backlog`() {
        inMemoryAmazonSqs.sendMessage(QUEUE_URL, MESSAGE_BODY)
        inMemoryAmazonSqs.sendMessage(QUEUE_URL, MESSAGE_BODY)
        receiveOneMessage(QUEUE_URL)
        sendDelayedMessage(QUEUE_URL)
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)

        assertThat(dlxJobManager().approximateBacklog("test")).isEqualTo(1)
    }

    @Test
    fun `refuses a dead-letter queue name where the live queue name belongs`() {
        val amazonDlxJobManager = dlxJobManager()

        assertThatThrownBy { amazonDlxJobManager.approximateDeadLetterCount("test_dlq") }
            .isIllegalArgumentException("test_dlq not found")
        assertThatThrownBy { amazonDlxJobManager.approximateBacklog("test_dlq") }
            .isIllegalArgumentException("test_dlq not found")
    }

    @Test
    fun `refuses to count a queue that has not been created yet`() {
        val amazonDlxJobManager = dlxJobManager(queueUrl = null, deadLetterQueueUrl = null)

        assertThatThrownBy { amazonDlxJobManager.approximateDeadLetterCount("test") }
            .isIllegalStateException("Dead-letter queue of test is not initialized")
        assertThatThrownBy { amazonDlxJobManager.approximateBacklog("test") }
            .isIllegalStateException("Queue test is not initialized")
    }

    @Test
    fun `counts no dead letters once they are replayed`() {
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)
        inMemoryAmazonSqs.sendMessage(DEAD_LETTER_QUEUE_URL, MESSAGE_BODY)
        val amazonDlxJobManager = dlxJobManager()

        amazonDlxJobManager.reenqueue(
            queue = "test_dlq",
            rawJobs = amazonDlxJobManager.scan("test_dlq", mapOf()),
            userName = "username",
        )

        assertThat(amazonDlxJobManager.approximateDeadLetterCount("test")).isEqualTo(0)
    }

    private fun dlxJobManager(
        queueUrl: String? = QUEUE_URL,
        deadLetterQueueUrl: String? = DEAD_LETTER_QUEUE_URL,
    ): AmazonSqsDlxJobManager {
        val jobConfig = TEST_DATA_JOB_CONFIG.copy()
        jobConfig.queueUrl = queueUrl
        jobConfig.deadLetterQueueUrl = deadLetterQueueUrl
        return AmazonSqsDlxJobManager(mutableMapOf(DataTestJob::class.java to jobConfig), gson, inMemoryAmazonSqs)
    }

    private fun receiveOneMessage(queueUrl: String) {
        inMemoryAmazonSqs.receiveMessage(
            ReceiveMessageRequest.builder().queueUrl(queueUrl).maxNumberOfMessages(1).build(),
        )
    }

    private fun sendDelayedMessage(queueUrl: String) {
        inMemoryAmazonSqs.sendMessage(
            SendMessageRequest.builder().queueUrl(queueUrl).messageBody(MESSAGE_BODY).delaySeconds(60).build(),
        )
    }
}
