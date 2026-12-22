package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.generation.HomepageLayoutCalculatorJob
import com.faire.layout.generation.PriorityHomepageLayoutCalculatorJob
import com.faire.layout.generation.RetailerHomepageRefreshRequestedEvent
import com.faire.layout.generation.RetailerHomepageRefreshRequestedEvent.Priority
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RetailerHomepageRefreshRequestedEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var consumer: RetailerHomepageRefreshRequestedEventConsumer

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `NORMAL priority publishes HomepageLayoutCalculatorJob`() {
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = null,
            priority = Priority.NORMAL,
        )

        consumer.consume(event)

        assertThat(jobPublisher.publishedJobsCount<HomepageLayoutCalculatorJob>()).isEqualTo(1)
    }

    @Test
    fun `HIGH priority publishes PriorityHomepageLayoutCalculatorJob`() {
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = null,
            priority = Priority.HIGH,
        )

        consumer.consume(event)

        assertThat(jobPublisher.publishedJobsCount<PriorityHomepageLayoutCalculatorJob>()).isEqualTo(1)
    }

    @Test
    fun `passes retailer token id as job identifier`() {
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = null,
            priority = Priority.NORMAL,
        )

        consumer.consume(event)

        val job = jobPublisher.mostRecentPublishedJob<HomepageLayoutCalculatorJob>()
        assertThat(job.identifier).isEqualTo(retailerToken.id)
    }

    @Test
    fun `parses locale key from event`() {
        val localeKey = LocaleKey.GERMAN
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = localeKey.toLocaleId(),
            priority = Priority.NORMAL,
        )

        consumer.consume(event)

        val job = jobPublisher.mostRecentPublishedJob<HomepageLayoutCalculatorJob>()
        assertThat(job.localeKey).isEqualTo(localeKey)
    }

    @Test
    fun `publishAt enqueues job as delayed publish`() {
        val publishAt = clock.currentDateTime().plusMinutes(3)
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = null,
            priority = Priority.NORMAL,
            publishAt = publishAt.millis,
        )

        consumer.consume(event)

        assertThat(jobPublisher.publishedJobsCount<HomepageLayoutCalculatorJob>()).isEqualTo(0)
        val delayedJobs = jobPublisher.getDelayedJobsByType<HomepageLayoutCalculatorJob>()
        assertThat(delayedJobs).hasSize(1)
        assertThat(delayedJobs.single().publishAt).isEqualTo(DateTime(publishAt.millis))
    }

    @Test
    fun `null locale key results in null localeKey on job`() {
        val event = RetailerHomepageRefreshRequestedEvent(
            retailerToken = retailerToken,
            localeKey = null,
            priority = Priority.NORMAL,
        )

        consumer.consume(event)

        val job = jobPublisher.mostRecentPublishedJob<HomepageLayoutCalculatorJob>()
        assertThat(job.localeKey).isNull()
    }
}
