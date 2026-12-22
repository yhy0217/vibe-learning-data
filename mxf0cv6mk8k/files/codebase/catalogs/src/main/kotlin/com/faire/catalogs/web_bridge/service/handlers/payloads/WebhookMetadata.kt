package com.faire.catalogs.web_bridge.service.handlers.payloads

import com.faire.core.env.Env
import com.google.gson.annotations.SerializedName

/**
 * Environment for webhook data routing
 */
internal enum class Environment {
    ENVIRONMENT_UNKNOWN,
    ENVIRONMENT_PRODUCTION,
    ENVIRONMENT_STAGING,
    ;

    /**
     * Extension function to convert data class Environment enum to string value for infrastructure routing
     */
    fun toInfrastructureString(env: Env): String {
        return when (this) {
            ENVIRONMENT_STAGING -> "staging"
            ENVIRONMENT_PRODUCTION -> env.name
            ENVIRONMENT_UNKNOWN -> env.name
        }
    }
}

/**
 * Metadata for page events from the webhook
 */
internal data class PageEventMetadata(
    val favicon: String? = null,
    val description: String? = null,
    val title: String? = null,
    val url: String? = null,

    @SerializedName("scrapeId")
    val scrapeId: String? = null,

    @SerializedName("sourceURL")
    val sourceUrl: String? = null,

    @SerializedName("statusCode")
    val statusCode: Int? = null,

    @SerializedName("creditsUsed")
    val creditsUsed: Int? = null,
)

/**
 * Custom metadata for the webhook configuration. This will be used to validate the webhook call with the ID saved
 * when initializing the crawl job.
 */
internal data class WebhookMetadata(
    // Target environment for data storage and queue publishing
    // Since we always use the production webhook, this allows us to save data in the staging S3 and SQS
    // If not set, defaults to ENVIRONMENT_PRODUCTION.
    val environment: Environment? = null,

    // Unique identifier for the webhook configuration
    // This is used to validate the webhook call.
    val key: String? = null,

    // The URL that is the entry point for the operation (crawl, etc)
    val url: String? = null,

    // Target SQS queue to publish jobs
    @SerializedName("sqs_queue")
    val sqsQueue: String? = null,

    // Target SQS output queue to publish jobs
    @SerializedName("sqs_output_queue")
    val sqsOutputQueue: String? = null,

    // Brand token for the webhook configuration
    // This is used to match the brand token with the brand token in the webhook call
    @SerializedName("brand_token")
    val brandToken: String? = null,

    // Pipeline type for the webhook configuration
    // This identifies which pipeline is being used for processing
    @SerializedName("pipeline_type")
    val pipelineType: String? = null,

    // Domain for the webhook configuration
    // This identifies the domain being crawled or processed
    val domain: String? = null,

    // Run token for identifying a specific crawl or processing run
    @SerializedName("run_token")
    val runToken: String? = null,

    // Entity token for identifying the entity associated with this webhook
    @SerializedName("entity_token")
    val entityToken: String? = null,

    // Entity type for identifying the type of entity associated with this webhook
    @SerializedName("entity_type")
    val entityType: String? = null,

    // Crawl token for identifying a specific crawl operation
    @SerializedName("crawl_token")
    val crawlToken: String? = null,
)
