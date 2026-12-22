package com.faire.catalogs.products.preorder

import com.faire.catalogs.products.preorder.task.ProductExpectedShipDateExpirationTask
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.PREORDERS)
internal class ProductExpectedShipDateExpirationTaskTest {
    private val jobPublisher = RecordingJobPublisher()

    @Test
    fun `doWork publishes BatchExpiredProductPreorderDateJob with no cursor`() {
        ProductExpectedShipDateExpirationTask(jobPublisher).doWork()

        assertThat(jobPublisher.publishedJobs)
            .containsExactly(BatchExpiredProductPreorderDateJob(previousCursor = null))
    }

    private class RecordingJobPublisher : JobPublisher {
        val publishedJobs = mutableListOf<MqJob>()

        override val maxDelay: Duration = Duration.ZERO

        override fun <J : MqJob> publish(job: J) {
            publishedJobs.add(job)
        }

        override fun <J : MqJob> publishInBatch(jobs: List<J>) {
            publishedJobs.addAll(jobs)
        }

        override fun <J : MqJob> publish(job: J, delay: Duration) {
            publishedJobs.add(job)
        }

        override fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>) {
            publishedJobs.addAll(jobs.map { it.job })
        }

        override fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime) {
            publishedJobs.add(job)
        }

        override fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>) {
            publishedJobs.addAll(jobs.map { it.job })
        }
    }
}
