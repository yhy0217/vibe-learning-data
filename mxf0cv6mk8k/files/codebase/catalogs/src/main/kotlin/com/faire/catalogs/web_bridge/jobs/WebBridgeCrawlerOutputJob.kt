package com.faire.catalogs.web_bridge.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataScienceHandledJob

/**
 * Job published when Firecrawl page events are processed.
 * This job is consumed by the Data Science team's external systems,
 * not by the backend's job handlers.
 *
 * Contains information about crawled web content that has been saved to S3.
 */
@DataScienceHandledJob
data class WebBridgeCrawlerOutputJob(
    /**
     * The unique identifier for the crawl request
     */
    val requestId: String,

    /**
     * The type of Firecrawl event that triggered this job
     */
    val eventType: String,

    /**
     * S3 bucket where the crawler output data is stored
     */
    val s3Bucket: String,

    /**
     * S3 key for the markdown file (e.g., "firecrawl/{requestId}/markdown.md").
     */
    val s3MarkdownKey: String,

    /**
     * S3 key for the raw HTML file (e.g., "firecrawl/{requestId}/rawHtml.html")
     */
    val s3RawHtmlKey: String,

    /**
     * S3 key for the cleaned HTML file (e.g., "firecrawl/{requestId}/html.html")
     */
    val s3HtmlKey: String? = null,

    /**
     * S3 key for the consolidated metadata CSV file at job level (e.g., "firecrawl/{requestId}/metadata.csv")
     */
    val s3MetadataCsvKey: String? = null,

    /**
     * Timestamp when the event was processed
     */
    val timestamp: String,

    /**
     * Crawled URL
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
     * HTTP status code returned when crawling the page
     */
    val pageStatusCode: Int? = null,

    /**
     * Crawl token for identifying a specific crawl operation
     */
    val crawlToken: String? = null,
) : MqJob
