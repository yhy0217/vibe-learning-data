package com.faire.catalogs.web_bridge.api.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob

/**
 * Job for updating the web bridge products Elasticsearch index.
 *
 * This job is published when products need to be indexed or deleted from the ES index.
 *
 * @property brandToken The brand token whose products should be updated
 * @property pageOptionTokens The specific page option tokens to update (empty means full brand sync)
 * @property updateType The type of update to perform
 * @property eventTimestampMillis The timestamp when the event occurred (for metrics)
 */
data class WebBridgeProductSearchIndexUpdateJob(
    val brandToken: Token<BRAND>,
    val pageOptionTokens: List<String>,
    val updateType: UpdateType,
    val eventTimestampMillis: Long,
) : MqJob {
    /**
     * The type of index update to perform.
     */
    enum class UpdateType {
        /**
         * Sync all products for the brand (used when pipeline completes)
         */
        FULL_SYNC,

        /**
         * Delete specific products from the index
         */
        DELETE,

        /**
         * Mark specific products as skipped in the index
         */
        MARK_SKIPPED,
    }
}
