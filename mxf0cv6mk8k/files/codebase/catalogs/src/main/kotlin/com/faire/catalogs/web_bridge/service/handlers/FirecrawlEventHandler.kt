package com.faire.catalogs.web_bridge.service.handlers

import com.amazonaws.AmazonServiceException
import com.faire.api.ApiException.Companion.serverError
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.catalogs.web_bridge.jobs.WebBridgeCrawlerOutputJob
import com.faire.catalogs.web_bridge.jobs.WebBridgeCrawlerStatusJob
import com.faire.catalogs.web_bridge.service.handlers.payloads.Environment
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlEventType
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgeFirecrawlWebhookRequest
import com.faire.catalogs.web_bridge.service.handlers.payloads.WebBridgePageMetadataJson
import com.faire.catalogs.web_bridge.settings.WebBridgeSetting
import com.faire.common.ContentDigest
import com.faire.common.DigestVersion
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.jobqueue.amazonsqs.QueueId
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration.ZERO

private const val S3_RETRY_MAX_ATTEMPTS = 3
private const val S3_RETRY_WAIT_DURATION_MS = 100L

private val logger = Logger.getLogger(ProductArea.WEB_BRIDGE)

/**
 * Concrete handler for processing different types of Firecrawl webhook events.
 * Switches on event types to provide event-specific processing logic.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class FirecrawlEventHandler @Inject constructor(
    private val s3Client: S3Client,
    private val settings: Settings,
    private val messageQueuePublisher: MessageQueuePublisher,
    private val gson: Gson,
    private val env: Env,
    private val clock: Clock,
    private val resilience: Resilience,
) {

    /**
     * Processes a Firecrawl webhook event based on its type.
     * Handles both crawl and batch_scrape event types.
     *
     * @param eventType The type of Firecrawl event to handle
     * @param request The webhook request containing event data
     */
    fun handleEvent(eventType: WebBridgeFirecrawlEventType, request: WebBridgeFirecrawlWebhookRequest) {
        logger.info(
            "Processing Firecrawl webhook event",
            metadata = mapOf(
                "eventType" to eventType.name,
                "requestId" to (request.id ?: "null"),
                "fullMetadata" to gson.toJson(request.metadata),
            ),
        )

        validateMetadata(request)

        when (eventType) {
            // Page events - save to S3 and publish output job
            WebBridgeFirecrawlEventType.CRAWL_PAGE,
            WebBridgeFirecrawlEventType.BATCH_SCRAPE_PAGE,
            -> handleCrawlPage(request)

            // Status events - publish status job only
            WebBridgeFirecrawlEventType.CRAWL_STARTED,
            WebBridgeFirecrawlEventType.CRAWL_COMPLETED,
            WebBridgeFirecrawlEventType.CRAWL_FAILED,
            WebBridgeFirecrawlEventType.BATCH_SCRAPE_STARTED,
            WebBridgeFirecrawlEventType.BATCH_SCRAPE_COMPLETED,
            WebBridgeFirecrawlEventType.BATCH_SCRAPE_FAILED,
            -> handleCrawlStatusEvent(eventType, request)
        }
    }

    private fun handleCrawlStatusEvent(
        eventType: WebBridgeFirecrawlEventType,
        request: WebBridgeFirecrawlWebhookRequest,
    ) {
        publishStatusToSqs(
            eventType = eventType,
            request = request,
            targetEnv = request.metadata?.environment ?: Environment.ENVIRONMENT_PRODUCTION,
        )
    }

    private fun handleCrawlPage(request: WebBridgeFirecrawlWebhookRequest) {
        val targetEnv = request.metadata?.environment ?: Environment.ENVIRONMENT_PRODUCTION
        val s3Info = saveDataToS3(request, targetEnv)
        publishOutputToSqs(
            request = request,
            s3Info = s3Info,
            targetEnv = request.metadata?.environment ?: Environment.ENVIRONMENT_PRODUCTION,
        )
    }

    private fun validateMetadata(request: WebBridgeFirecrawlWebhookRequest) {
        // TODO: Implement Snowflake validation
        logger.info("Validating metadata against Snowflake for request ID: ${request.id}")
    }

    /**
     * Persists the *markdown* and *rawHtml* payloads from the Firecrawl webhook request to S3.
     *
     *   <bucket>/firecrawl/<job_id>/<url_md5_hash>/markdown.md
     *   <bucket>/firecrawl/<job_id>/<url_md5_hash>/rawHtml.html
     *   <bucket>/firecrawl/<job_id>/<url_md5_hash>/html.html
     *   <bucket>/firecrawl/<job_id>/<url_md5_hash>/metadata.json
     *
     * The function aggregates the markdown/rawHtml coming from the `data` list of the request
     * (if the field is missing it will save an empty file) and returns the S3 information
     * so callers can reference it when publishing follow-up jobs.
     *
     * Each crawl.page event gets a unique subdirectory based on the MD5 hash of the URL
     * to prevent overwrites when multiple page events arrive for the same crawl job ID.
     * MD5 is used to ensure a fixed-length path regardless of URL length.
     *
     * The metadata.json file is stored per-page to avoid race conditions when multiple
     * page events arrive concurrently for the same job.
     */
    private fun saveDataToS3(
        request: WebBridgeFirecrawlWebhookRequest,
        targetEnv: Environment,
    ): S3OutputInfo {
        val id = requireRequestNotNullOrBlank(request.id) { "Request ID is required" }
        val baseBucket = settings.get(WebBridgeSetting.WEB_BRIDGE_CATALOG_S3_CRAWLER_OUTPUT_BUCKET)
        val targetEnvString = targetEnv.toInfrastructureString(env)
        val bucket = s3Client.bucketName(baseBucket, targetEnvString)

        // Extract URL from the request to create a unique subdirectory
        val url = FirecrawlPageUrlResolver.resolve(request) ?: "unknown_page_${clock.currentTimeMillis()}"

        val urlHash = ContentDigest.hex(url, DigestVersion.SHA_256)
        val basePath = "firecrawl/$id/$urlHash/"
        val markdownKey = "${basePath}markdown.md"
        val rawHtmlKey = "${basePath}rawHtml.html"
        val htmlKey = "${basePath}html.html"

        // Metadata is stored per-page as JSON to avoid S3 race conditions
        val metadataCsvKey = "${basePath}metadata.json"

        // Collect markdown and rawHtml content from all data entries, joining with newlines when multiple
        val markdownContent = request.data?.mapNotNull { it.markdown }?.joinToString(separator = "\n") ?: ""

        // Collect rawHtml content from the data class field
        val rawHtmlContent = request.data?.mapNotNull { it.rawHtml }?.joinToString(separator = "\n") ?: ""

        // Collect cleaned html content from the data class field
        val htmlContent = request.data?.mapNotNull { it.html }?.joinToString(separator = "\n") ?: ""

        val markdownEntriesCount = request.data?.count { it.markdown != null } ?: 0
        val rawHtmlEntriesCount = request.data?.count { it.rawHtml != null } ?: 0
        val htmlEntriesCount = request.data?.count { it.html != null } ?: 0

        // Log the aggregated content statistics before persisting to S3 to help diagnose empty-file issues
        logger.info(
            "Aggregated Firecrawl payload for S3 upload",
            metadata = mapOf(
                "requestId" to id,
                "url" to url,
                "urlHash" to urlHash,
                "s3Path" to basePath,
                "markdownEntries" to markdownEntriesCount.toString(),
                "rawHtmlEntries" to rawHtmlEntriesCount.toString(),
                "htmlEntries" to htmlEntriesCount.toString(),
                "markdownBytes" to markdownContent.toByteArray().size.toString(),
                "rawHtmlBytes" to rawHtmlContent.toByteArray().size.toString(),
                "htmlBytes" to htmlContent.toByteArray().size.toString(),
            ),
        )

        saveToS3WithRetry(bucket, markdownKey, markdownContent)
        saveToS3WithRetry(bucket, rawHtmlKey, rawHtmlContent)
        saveToS3WithRetry(bucket, htmlKey, htmlContent)

        savePageMetadataJsonToS3(
            bucket = bucket,
            metadataKey = metadataCsvKey,
            metadata = WebBridgePageMetadataJson(
                originalUrl = url,
                requestId = id,
                entityToken = request.metadata?.entityToken ?: "",
                entityType = request.metadata?.entityType ?: "",
                pipelineType = request.metadata?.pipelineType ?: "",
                crawlToken = request.metadata?.crawlToken,
            ),
        )

        logger.info("Data saved to S3 at path $basePath for crawl job ID: $id")

        return S3OutputInfo(
            bucket = bucket,
            markdownKey = markdownKey,
            rawHtmlKey = rawHtmlKey,
            htmlKey = htmlKey,
            metadataCsvKey = metadataCsvKey,
        )
    }

    private fun publishOutputToSqs(
        request: WebBridgeFirecrawlWebhookRequest,
        s3Info: S3OutputInfo,
        targetEnv: Environment,
    ) {
        val requestId = requireRequestNotNullOrBlank(request.id) { "Request ID is required" }
        val eventType = requireRequestNotNull(request.type) { "Request type is required" }
        val job = WebBridgeCrawlerOutputJob(
            requestId = requestId,
            eventType = eventType,
            s3Bucket = s3Info.bucket,
            s3MarkdownKey = s3Info.markdownKey,
            s3RawHtmlKey = s3Info.rawHtmlKey,
            s3HtmlKey = s3Info.htmlKey,
            s3MetadataCsvKey = s3Info.metadataCsvKey,
            timestamp = request.timestamp ?: "",
            url = FirecrawlPageUrlResolver.resolve(request) ?: "",
            brandToken = request.metadata?.brandToken,
            pipelineType = request.metadata?.pipelineType,
            domain = request.metadata?.domain,
            runToken = request.metadata?.runToken,
            entityToken = request.metadata?.entityToken,
            pageStatusCode = request.data?.firstOrNull()?.metadata?.statusCode,
            crawlToken = request.metadata?.crawlToken,
        )

        publishJobToSqs<WebBridgeCrawlerOutputJob>(
            job = job,
            requestId = requestId,
            queueName = request.metadata?.sqsOutputQueue,
            fallbackQueueName = settings.get(WebBridgeSetting.WEB_BRIDGE_CATALOG_CRAWLER_OUTPUT_SQS_QUEUE_NAME),
            targetEnvironment = targetEnv,
        )
    }

    /**
     * Generic method to publish any job type to SQS with proper metadata and error handling.
     * This method handles all the infrastructure concerns for SQS publishing.
     */
    private inline fun <reified T : MqJob> publishJobToSqs(
        job: T,
        requestId: String,
        queueName: String?,
        fallbackQueueName: String,
        targetEnvironment: Environment,
    ) {
        val envString = targetEnvironment.toInfrastructureString(env)
        val queueId = queueName ?: "${envString}_$fallbackQueueName"

        // Add metadata similar to JobSerializer for troubleshooting
        val metadata = buildJobMetadata()

        val message = messageQueuePublisher.createMessage(
            queueId = QueueId(queueId),
            body = gson.toJson(job),
            delay = ZERO,
            metadata = metadata,
            sideData = job,
        )

        val result = messageQueuePublisher.publishMessages(listOf(message))

        if (result.failures.isNotEmpty()) {
            val failuresSummary = result.failures.joinToString { failure ->
                "code=${failure.failureCode}, message=${failure.failureMessage}"
            }

            logger.error(
                message = "Failed to publish ${T::class.java.simpleName} to SQS for request ID: $requestId",
                metadata = mapOf(
                    "queueName" to queueId,
                    "failures" to failuresSummary,
                ),
            )
            throw serverError("Failed to publish job to SQS")
        }
    }

    private fun publishStatusToSqs(
        eventType: WebBridgeFirecrawlEventType,
        request: WebBridgeFirecrawlWebhookRequest,
        targetEnv: Environment,
    ) {
        val requestId = requireRequestNotNullOrBlank(request.id) { "Request ID is required" }

        val job = WebBridgeCrawlerStatusJob(
            requestId = requestId,
            eventType = eventType.eventType,
            success = request.success ?: false,
            error = request.error,
            timestamp = request.timestamp ?: "",
            url = request.metadata?.url ?: "",
            brandToken = request.metadata?.brandToken,
            pipelineType = request.metadata?.pipelineType,
            domain = request.metadata?.domain,
            runToken = request.metadata?.runToken,
            entityToken = request.metadata?.entityToken,
            crawlToken = request.metadata?.crawlToken,
        )

        publishJobToSqs<WebBridgeCrawlerStatusJob>(
            job = job,
            requestId = requestId,
            queueName = request.metadata?.sqsQueue,
            fallbackQueueName = settings.get(WebBridgeSetting.WEB_BRIDGE_CATALOG_CRAWLER_STATUS_SQS_QUEUE_NAME),
            targetEnvironment = targetEnv,
        )
    }

    /**
     * Builds metadata for SQS messages to help with troubleshooting.
     * Similar to what JobSerializer adds automatically.
     */
    private fun buildJobMetadata(): Map<String, String> {
        val metadata = mutableMapOf<String, String>()

        if (LoggingMdc.rootOperationId() != null) {
            metadata[JobPublisher.ROOT_OPERATION_ID_HEADER_NAME] = LoggingMdc.rootOperationId()!!
        }

        if (LoggingMdc.rootOperationType() != null) {
            metadata[JobPublisher.ROOT_OPERATION_TYPE_HEADER_NAME] = LoggingMdc.rootOperationType()!!
        }

        if (LoggingMdc.operationId() != null) {
            metadata[JobPublisher.PARENT_OPERATION_ID_HEADER_NAME] = LoggingMdc.operationId()!!
        }

        if (LoggingMdc.operationType() != null) {
            metadata[JobPublisher.PARENT_OPERATION_TYPE_HEADER_NAME] = LoggingMdc.operationType()!!
        }

        return metadata
    }

    /**
     * Saves metadata for a crawled page to a unique JSON file in S3.
     * This avoids race conditions associated with appending to a shared CSV file.
     */
    private fun savePageMetadataJsonToS3(
        bucket: String,
        metadataKey: String,
        metadata: WebBridgePageMetadataJson,
    ) {
        saveToS3WithRetry(bucket, metadataKey, gson.toJson(metadata))
    }

    /**
     * Saves content to S3 with retry logic for handling S3 SlowDown throttling errors.
     * Uses exponential backoff with jitter to avoid thundering herd problems.
     */
    private fun saveToS3WithRetry(bucket: String, key: String, content: String) {
        resilience
            .retry(
                maxAttempts = S3_RETRY_MAX_ATTEMPTS,
                waitDuration = S3_RETRY_WAIT_DURATION_MS,
                retryExceptions = listOf(AmazonServiceException::class.java),
                failAfterMaxAttempts = true,
            )
            .execute("s3-put-$bucket-$key") {
                s3Client.put(bucket, key, content)
            }
    }

    /**
     * Information about S3 files created for the crawler output
     */
    private data class S3OutputInfo(
        val bucket: String,
        val markdownKey: String,
        val rawHtmlKey: String,
        val htmlKey: String,
        val metadataCsvKey: String,
    )
}
