package com.faire.layout.actions.seo

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.EmptyHtmlReasonEnum.EmptyHtmlReason

internal object BotCaptureRequestValidator {
    internal const val MAX_HTML_CHARS = 5_000_000

    internal const val MAX_CAPTURE_SIZE_MB = 5.0

    fun validate(request: CaptureBotTrafficRequest): Pair<String?, EmptyHtmlReason?> {
        requireRequestNotNullOrBlank(request.url) { "url is required" }
        requireRequestNotNull(request.httpStatusCode) { "httpStatusCode is required" }

        val htmlSizeMb = requireRequestNotNull(request.htmlSizeMb) { "htmlSizeMb is required" }
        requireRequest(htmlSizeMb >= 0.0) { "htmlSizeMb must be non-negative, got $htmlSizeMb" }

        val htmlWithReason = if (htmlSizeMb > MAX_CAPTURE_SIZE_MB) {
            requireRequest(request.html == null) {
                "passed in html should be null if the size is over $MAX_CAPTURE_SIZE_MB"
            }
            null to EmptyHtmlReason.OVER_SIZE_LIMIT
        } else {
            val providedHtml = requireRequestNotNullOrBlank(request.html) {
                "Must pass in valid html when size is less than $MAX_CAPTURE_SIZE_MB"
            }
            if (providedHtml.length > MAX_HTML_CHARS) {
                null to EmptyHtmlReason.OVER_CHARACTER_LIMIT
            } else {
                providedHtml to null
            }
        }

        requireRequestNotNull(request.capturedAtUnixEpochSeconds) { "capturedAtUnixEpochSeconds is required" }
        requireRequestNotNullOrBlank(request.userAgent) { "userAgent is required" }
        requireRequestNotNull(request.timeToFirstByteMs) { "timeToFirstByteMs is required" }
        requireRequestNotNull(request.htmlCompletedMs) { "htmlCompletedMs is required" }
        requireRequestNotNull(request.isForceRecordHtml) { "isForceRecordHtml is required" }

        return htmlWithReason
    }
}
