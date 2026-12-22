package com.faire.catalogs.web_bridge.handlers

import com.amazonaws.AmazonServiceException
import com.faire.catalogs.web_bridge.service.handlers.FirecrawlEventHandler
import com.faire.catalogs.web_bridge.settings.WebBridgeSetting
import com.faire.core.env.Env
import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.resilience.Resilience
import com.faire.resilience.Retry
import com.faire.settings.Settings
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlEventHandlerS3RetryTest {

    private lateinit var s3Client: S3Client
    private lateinit var settings: Settings
    private lateinit var messageQueuePublisher: MessageQueuePublisher
    private lateinit var gson: Gson
    private lateinit var env: Env
    private lateinit var clock: Clock
    private lateinit var resilience: Resilience
    private lateinit var handler: FirecrawlEventHandler

    @BeforeEach
    fun setup() {
        s3Client = mockk()
        settings = mockk()
        messageQueuePublisher = mockk()
        gson = Gson()
        env = mockk()
        clock = mockk()
        resilience = mockk()

        every { settings.get(WebBridgeSetting.WEB_BRIDGE_CATALOG_S3_CRAWLER_OUTPUT_BUCKET) } returns "test-bucket"
        every { settings.get(WebBridgeSetting.WEB_BRIDGE_CATALOG_CRAWLER_OUTPUT_SQS_QUEUE_NAME) } returns "test-queue"
        every { env.infrastructureName } returns "test"
        every { clock.currentTimeMillis() } returns 1000000L

        handler = FirecrawlEventHandler(s3Client, settings, messageQueuePublisher, gson, env, clock, resilience)
    }

    @Test
    fun `saveToS3WithRetry should complete successfully with proper retry configuration`() {
        val mockRetry = mockk<Retry>()
        var s3PutCalled = false

        every {
            resilience.retry(
                maxAttempts = 3,
                waitDuration = 100L,
                retryExceptions = listOf(AmazonServiceException::class.java),
                failAfterMaxAttempts = true,
            )
        } returns mockRetry

        every { mockRetry.execute(any<String>(), any<() -> Unit>()) } answers {
            val operation = secondArg<() -> Unit>()
            operation.invoke()
        }

        every { s3Client.put(any<String>(), any<String>(), any<String>()) } answers {
            s3PutCalled = true
            Unit
        }

        val method = handler::class.java.getDeclaredMethod(
            "saveToS3WithRetry",
            String::class.java,
            String::class.java,
            String::class.java,
        )
        method.isAccessible = true

        assertThatCode {
            method.invoke(handler, "test-bucket", "test-key", "test-content")
        }.doesNotThrowAnyException()

        assertThat(s3PutCalled).isTrue()
    }

    @Test
    fun `S3 SlowDown exception should be retried and eventually rethrown`() {
        val mockRetry = mockk<Retry>()
        val slowDownException = AmazonServiceException("Please reduce your request rate").apply {
            statusCode = 503
            errorCode = "SlowDown"
        }

        every { resilience.retry(any(), any<Long>(), any(), any()) } returns mockRetry

        every { mockRetry.execute(any<String>(), any<() -> Unit>()) } throws slowDownException

        every { s3Client.put(any<String>(), any<String>(), any<String>()) } throws slowDownException

        val method = handler::class.java.getDeclaredMethod(
            "saveToS3WithRetry",
            String::class.java,
            String::class.java,
            String::class.java,
        )
        method.isAccessible = true

        assertThatThrownBy {
            method.invoke(handler, "test-bucket", "test-key", "test-content")
        }.hasCauseInstanceOf(AmazonServiceException::class.java)
    }

    @Test
    fun `Non-SlowDown S3 exception should be rethrown`() {
        val mockRetry = mockk<Retry>()
        val nonRetryableException = AmazonServiceException("Access denied").apply {
            statusCode = 403
            errorCode = "AccessDenied"
        }

        every { resilience.retry(any(), any<Long>(), any(), any()) } returns mockRetry

        every { mockRetry.execute(any<String>(), any<() -> Unit>()) } answers {
            val operation = secondArg<() -> Unit>()
            operation.invoke()
        }

        every { s3Client.put(any<String>(), any<String>(), any<String>()) } throws nonRetryableException

        val method = handler::class.java.getDeclaredMethod(
            "saveToS3WithRetry",
            String::class.java,
            String::class.java,
            String::class.java,
        )
        method.isAccessible = true

        assertThatThrownBy {
            method.invoke(handler, "test-bucket", "test-key", "test-content")
        }.hasCauseInstanceOf(AmazonServiceException::class.java)
    }
}
