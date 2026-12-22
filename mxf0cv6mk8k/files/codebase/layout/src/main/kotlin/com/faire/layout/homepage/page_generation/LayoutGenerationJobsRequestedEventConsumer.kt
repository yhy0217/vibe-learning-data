package com.faire.layout.homepage.page_generation

import com.faire.address.Country
import com.faire.address.isInCountryGroup
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.env.AwsRegion
import com.faire.core.event.SingleEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER
import com.faire.layout.generation.PublishLayoutGenerationJobsRequestedEvent
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.retailers.country
import com.faire.proto.data.CountryGroup
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes [PublishLayoutGenerationJobsRequestedEvent] in the layout service and enqueues a
 * [LayoutGenerationJobsRequestedJob] so the publish-jobs work runs in a retailer-scoped action
 * context (see [LayoutGenerationJobsRequestedJobHandler]) and matches the monolith's behaviour.
 *
 * Gated by [ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER] so the consumption can
 * be enabled or disabled per-region without redeploying.
 *
 * In non-primary (EU) regions, only enqueues jobs for EU retailers (those based in
 * [CountryGroup.FAIRELY_EUROPEAN_REGION] or Great Britain) to avoid processing US retailer
 * workloads on EU region resources. Great Britain is included because the edge router routes
 * UK IP traffic to the EU region, matching the same definition used by [AdsRegion].EUR.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class LayoutGenerationJobsRequestedEventConsumer @Inject internal constructor(
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val awsRegion: AwsRegion,
    private val wireCache: WireCache,
) : SingleEventConsumer<PublishLayoutGenerationJobsRequestedEvent> {
    override fun consume(event: PublishLayoutGenerationJobsRequestedEvent) {
        if (!settings.get(ENABLE_LAYOUT_GENERATION_JOBS_REQUESTED_EVENT_CONSUMER)) {
            return
        }

        if (!awsRegion.isPrimaryRegion && !isEuRetailer(event.retailerToken)) {
            return
        }

        jobPublisher.publish(
            LayoutGenerationJobsRequestedJob(
                retailerToken = event.retailerToken,
                localeKey = event.localeKey,
            ),
        )
    }

    private fun isEuRetailer(retailerToken: Token<RETAILER>): Boolean {
        val country = wireCache.getRetailer(retailerToken)?.country() ?: return false
        return country.isInCountryGroup(CountryGroup.FAIRELY_EUROPEAN_REGION) || country == Country.GBR
    }
}
