package com.faire.catalogs.web_bridge.service

import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob
import com.faire.catalogs.web_bridge.api.jobs.WebBridgeProductSearchIndexUpdateJob.UpdateType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared helper for publishing [WebBridgeProductSearchIndexUpdateJob]s.
 *
 * Used by entity listeners that react to run completion, import job item
 * completion, and skipped product replication.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeElasticsearchIndexJobPublisher @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val clockProvider: Provider<Clock>,
) {
    private val jobPublisher: JobPublisher by lazy { jobPublisherProvider.get() }
    private val clock: Clock by lazy { clockProvider.get() }

    fun publish(
        brandToken: Token<BRAND>,
        pageOptionTokens: List<String>,
        updateType: UpdateType,
    ) {
        jobPublisher.publish(
            WebBridgeProductSearchIndexUpdateJob(
                brandToken = brandToken,
                pageOptionTokens = pageOptionTokens,
                updateType = updateType,
                eventTimestampMillis = clock.currentTimeMillis(),
            ),
        )
    }
}
