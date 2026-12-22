package com.faire.layout.homepage.page_generation

import com.faire.core.event.SingleEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.generation.HomepageLayoutCalculatorJob
import com.faire.layout.generation.PriorityHomepageLayoutCalculatorJob
import com.faire.layout.generation.RetailerHomepageRefreshRequestedEvent
import com.faire.layout.generation.RetailerHomepageRefreshRequestedEvent.Priority
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class RetailerHomepageRefreshRequestedEventConsumer @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : SingleEventConsumer<RetailerHomepageRefreshRequestedEvent> {
    override fun consume(event: RetailerHomepageRefreshRequestedEvent) {
        val localeKey = event.localeKey?.let { LocaleKey.parseOrNull(it) }
        val job = when (event.priority) {
            Priority.NORMAL -> HomepageLayoutCalculatorJob(
                identifier = event.retailerToken.id,
                localeKey = localeKey,
            )
            Priority.HIGH -> PriorityHomepageLayoutCalculatorJob(
                identifier = event.retailerToken.id,
                localeKey = localeKey,
            )
        }
        val publishAt = event.publishAt?.let { DateTime(it) }
        if (publishAt != null) {
            jobPublisher.delayedPublish(job = job, publishAt = publishAt)
        } else {
            jobPublisher.publish(job)
        }
    }
}
