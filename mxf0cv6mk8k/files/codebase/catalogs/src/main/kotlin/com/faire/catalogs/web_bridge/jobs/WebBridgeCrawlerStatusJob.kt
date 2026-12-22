package com.faire.catalogs.web_bridge.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataScienceHandledJob

/**
 * Job published when Firecrawl status events are processed (started, completed, failed).
 * This job is consumed by the Data Science team's external systems,
 * not by the backend's job handlers.
 *
 * Contains information about the crawler status change events.
 */
@DataScienceHandledJob
data class WebBridgeCrawlerStatusJob(
    /**
     * The unique identifier for the crawl request
     */
    val requestId: String,

    /**
     * The type of Firecrawl event (CRAWL_STARTED, CRAWL_COMPLETED, CRAWL_FAILED)
     */
    val eventType: String,

    /**
     * Whether the crawl was successful or not
     */
    val success: Boolean,

    /**
     * Error message if success is false, null otherwise
     */
    val error: String? = null,

    /**
     * Timestamp when the event was processed
     */
    val timestamp: String,

    /**
     * The starting URL for the crawling process
     */
    val url: String,

    /**
     * Brand token associated with this crawl request
     */
    val brandToken: String? = null,

    /**
     * Pipeline type for processing this crawl request
     */
    val pipelineType: String? = null,

    /**
     * Domain being crawled or processed
     */
    val domain: String? = null,

    /**
     * Run token for identifying a specific crawl or processing run
     */
    val runToken: String? = null,

    /**
     * Entity token for identifying the entity associated with this crawl
     */
    val entityToken: String? = null,

    /**
     * Crawl token for identifying a specific crawl operation
     */
    val crawlToken: String? = null,
) : MqJob
