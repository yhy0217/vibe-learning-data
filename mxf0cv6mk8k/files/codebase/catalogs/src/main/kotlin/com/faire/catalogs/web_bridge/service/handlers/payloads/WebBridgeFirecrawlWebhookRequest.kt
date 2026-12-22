package com.faire.catalogs.web_bridge.service.handlers.payloads

import com.google.gson.annotations.SerializedName

/**
 * The content of the webhook event when the type is "page"
 */
internal data class Data(
    val markdown: String? = null,
    val metadata: PageEventMetadata? = null,
    val warning: String? = null,
    val html: String? = null,

    @SerializedName("rawHtml")
    val rawHtml: String? = null,
)

/**
 * Mapped from https://docs.firecrawl.dev/features/webhooks#payload-fields
 */
internal data class WebBridgeFirecrawlWebhookRequest(
    // Indicates whether the operation was successful.
    val success: Boolean? = null,

    // crawl.started, crawl.completed, crawl.failed, or crawl.page.
    val type: String? = null,

    // The ID of the crawl job that this webhook is associated with.
    val id: String? = null,

    // The content of the webhook event when the type is "page".
    val data: List<Data>? = null,

    // Custom metadata for the webhook configuration. This will be used to validate the webhook call with the ID saved
    // when initializing the crawl job.
    val metadata: WebhookMetadata? = null,

    // Only populated if success is false.
    val error: String? = null,

    // Timestamp of the webhook event, in ISO 8601 format.
    val timestamp: String? = null,
)
