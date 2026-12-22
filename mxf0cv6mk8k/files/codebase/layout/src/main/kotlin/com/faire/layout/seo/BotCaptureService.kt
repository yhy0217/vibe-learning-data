package com.faire.layout.seo

import com.faire.common.toDateTime
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.layout.persistence.DbBotCaptureMetadata
import com.faire.layout.seo.EmptyHtmlReasonEnum.EmptyHtmlReason
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.seo.metrics.RobotMetaTagPageType
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeConstants
import java.io.ByteArrayInputStream

private const val BUCKET_LOGICAL_NAME = "temp-deleted-after-30-days"
private const val BOT_CAPTURE_FOLDER = "bot-capture"
private const val HTML_CONTENT_TYPE = "text/html"

private val logger = Logger.getLogger(ProductArea.SEO)

@Singleton
@OpenForTesting
internal class BotCaptureService @Inject constructor(
    private val s3Client: S3Client,
    private val transactor: Transactor,
    private val dbBotCaptureMetadataFactory: DbBotCaptureMetadata.Factory,
) {
    fun record(request: CaptureBotTrafficRequest, emptyHtmlReason: EmptyHtmlReason? = null): CaptureBotTrafficResponse {
        val pageType = request.url?.let { BotCaptureResolver.getPageType(it) } ?: RobotMetaTagPageType.UNKNOWN
        val metadataId = Id.generate<DbBotCaptureMetadata>()

        val html = request.html
        val userAgent = request.userAgent
        val fileName = if (emptyHtmlReason == null && !html.isNullOrBlank() && !userAgent.isNullOrBlank()) {
            "$BOT_CAPTURE_FOLDER/${BotCaptureResolver.resolveBotFolder(userAgent)}/" +
                BotCaptureResolver.resolveHtmlFileName(metadataId.longValue(), pageType.name, userAgent)
        } else {
            null
        }
        val s3ObjectKey = fileName?.let { "$BUCKET_LOGICAL_NAME/$it" }

        val isCaptureMetadataSuccessful =
            writeMetadata(request, metadataId, pageType, emptyHtmlReason, s3ObjectKey)

        val isCaptureHtmlSuccessful = if (isCaptureMetadataSuccessful && fileName != null && !html.isNullOrBlank()) {
            uploadHtmlToS3(fileName, html)
        } else {
            false
        }

        return CaptureBotTrafficResponse(
            isCaptureMetadataSuccessful = isCaptureMetadataSuccessful,
            isCaptureHtmlSuccessful = isCaptureHtmlSuccessful,
            metadataUniqueId = if (isCaptureMetadataSuccessful) metadataId.longValue().toString() else "",
            emptyHtmlReason = emptyHtmlReason,
        )
    }

    private fun writeMetadata(
        request: CaptureBotTrafficRequest,
        metadataId: Id<DbBotCaptureMetadata>,
        pageType: RobotMetaTagPageType,
        emptyHtmlReason: EmptyHtmlReason?,
        s3ObjectKey: String?,
    ): Boolean {
        val url = checkNotNull(request.url) { "url must be validated before record" }
        val userAgent = checkNotNull(request.userAgent) { "userAgent must be validated before record" }
        val httpStatusCode = checkNotNull(request.httpStatusCode) { "httpStatusCode must be validated before record" }
        val htmlSizeMb = checkNotNull(request.htmlSizeMb) { "htmlSizeMb must be validated before record" }
        val timeToFirstByteMs =
            checkNotNull(request.timeToFirstByteMs) { "timeToFirstByteMs must be validated before record" }
        val htmlCompletedMs =
            checkNotNull(request.htmlCompletedMs) { "htmlCompletedMs must be validated before record" }
        val capturedAtSeconds =
            checkNotNull(request.capturedAtUnixEpochSeconds) { "capturedAtUnixEpochSeconds must be validated before record" }
        val isForceRecordHtml =
            checkNotNull(request.isForceRecordHtml) { "isForceRecordHtml must be validated before record" }

        return try {
            transactor.callPrimary { session ->
                dbBotCaptureMetadataFactory.create(
                    session = session,
                    id = metadataId,
                    url = url,
                    pageType = pageType,
                    userAgent = userAgent,
                    httpStatusCode = httpStatusCode,
                    htmlSizeMb = htmlSizeMb,
                    timeToFirstByteMs = timeToFirstByteMs,
                    htmlCompletedMs = htmlCompletedMs,
                    capturedAt = (capturedAtSeconds * DateTimeConstants.MILLIS_PER_SECOND).toDateTime(),
                    isForceRecordHtml = isForceRecordHtml,
                    botName = BotCaptureResolver.getBotName(userAgent),
                    emptyHtmlReason = emptyHtmlReason,
                    s3ObjectKey = s3ObjectKey,
                )
            }
            true
        } catch (e: Exception) {
            logger.error(e, "Failed to write bot capture metadata to CRDB")
            false
        }
    }

    private fun uploadHtmlToS3(fileName: String, html: String): Boolean {
        return try {
            val htmlBytes = html.toByteArray()
            s3Client.put(
                bucketName = BUCKET_LOGICAL_NAME,
                fileName = fileName,
                inputStream = ByteArrayInputStream(htmlBytes),
                contentLength = htmlBytes.size.toLong(),
                contentType = HTML_CONTENT_TYPE,
            )
            true
        } catch (e: Exception) {
            logger.error(e, "Failed to upload bot capture html to S3 for $fileName")
            false
        }
    }
}
