package com.faire.misk.jobs

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.PublishJobRequest
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest
@TagProductArea(ProductArea.EVENTS)
internal class JobPublishActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestMiskCoreModule(),
        TestJobPublisherModule(),
        AmazonSqsQueueConfig
            .builder<TestPublishJob>()
            .queueName("test-publish")
            .handlerClass<TestPublishJobHandler>()
            .buildModule(),
    )

    @Inject
    private lateinit var jobPublishAction: JobPublishAction

    @Test
    fun `publishing to a queue that doesn't exist will lead to a 404`() {
        assertThatThrownBy {
            jobPublishAction.PublishJob(PublishJobRequest(queue = "not-exist", jobJson = "{}"))
        }.isNotFound()
    }

    @Test
    fun `queue name is required when publishing jobs`() {
        assertThatThrownBy {
            jobPublishAction.PublishJob(PublishJobRequest(jobJson = "{}"))
        }.isBadRequest("queue is required")
    }

    @Test
    fun `jobJson is required when publishing jobs`() {
        assertThatThrownBy {
            jobPublishAction.PublishJob(PublishJobRequest(queue = "test-publish"))
        }.isBadRequest("jobJson is required")
    }

    @Test
    fun `publishing with invalid JSON will lead to a 400`() {
        assertThatThrownBy {
            jobPublishAction.PublishJob(PublishJobRequest(queue = "test-publish", jobJson = "invalid-json"))
        }.isBadRequest()
    }

    @Test
    fun `publishing a valid job succeeds`() {
        assertThatCode {
            jobPublishAction.PublishJob(PublishJobRequest(queue = "test-publish", jobJson = "{}"))
        }.doesNotThrowAnyException()
    }

    @TagProductArea(ProductArea.TEST)
    private class TestPublishJob : MqJob

    @Singleton
    @TagProductArea(ProductArea.TEST)
    private class TestPublishJobHandler @Inject constructor() : JobHandler<TestPublishJob> {
        override fun handle(job: TestPublishJob): JobRun {
            return JobRun.done()
        }
    }
}
