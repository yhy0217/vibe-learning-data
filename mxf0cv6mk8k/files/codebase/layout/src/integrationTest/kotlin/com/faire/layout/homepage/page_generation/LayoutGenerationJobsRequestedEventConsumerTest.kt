package com.faire.layout.homepage.page_generation

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.LayoutServiceSetting.ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.generation.PublishLayoutGenerationJobsRequestedEvent
import com.faire.localization.LocaleKey
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutGenerationJobsRequestedEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var consumer: LayoutGenerationJobsRequestedEventConsumer

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `publishes layout generation jobs requested job carrying retailer token and locale key`() {
        val event = PublishLayoutGenerationJobsRequestedEvent(
            retailerToken = retailerToken,
            localeKey = LocaleKey.GERMAN.toLocaleId(),
        )

        consumer.consume(event)

        val jobs = jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().retailerToken()).isEqualTo(retailerToken)
        assertThat(jobs.single().localeKey).isEqualTo(LocaleKey.GERMAN.toLocaleId())
    }

    @Test
    fun `publishes job for any retailer in primary region regardless of country`() {
        val event = PublishLayoutGenerationJobsRequestedEvent(
            retailerToken = retailerToken,
            localeKey = LocaleKey.ENGLISH.toLocaleId(),
        )

        consumer.consume(event)

        assertThat(jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>()).hasSize(1)
    }

    @Test
    fun `does not publish job when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER, false)

        val event = PublishLayoutGenerationJobsRequestedEvent(
            retailerToken = retailerToken,
            localeKey = LocaleKey.GERMAN.toLocaleId(),
        )

        consumer.consume(event)

        assertThat(jobPublisher.publishedJobs<LayoutGenerationJobsRequestedJob>()).isEmpty()
    }
}
