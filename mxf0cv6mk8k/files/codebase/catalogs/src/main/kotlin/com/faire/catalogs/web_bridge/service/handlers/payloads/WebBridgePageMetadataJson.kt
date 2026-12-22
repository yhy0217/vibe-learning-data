package com.faire.catalogs.web_bridge.service.handlers.payloads

import com.google.gson.annotations.SerializedName

/**
 * Metadata for a crawled page saved to S3 as JSON.
 */
internal data class WebBridgePageMetadataJson(
    @SerializedName("original_url") val originalUrl: String,
    @SerializedName("request_id") val requestId: String,
    @SerializedName("entity_token") val entityToken: String,
    @SerializedName("entity_type") val entityType: String,
    @SerializedName("pipeline_type") val pipelineType: String,
    @SerializedName("crawl_token") val crawlToken: String? = null,
)
