package com.faire.layout.actions.seo

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.actions.seo.BotCaptureRequestValidator.MAX_CAPTURE_SIZE_MB
import com.faire.layout.persistence.DbBotCaptureMetadata
import com.faire.layout.seo.BotCaptureService
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.persistence.Transactor
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class BotCaptureActionValidationTest {
    private val action = BotCaptureAction(
        botCaptureService = BotCaptureService(
            s3Client = mockk(relaxed = true),
            transactor = mockk<Transactor>(relaxed = true),
            dbBotCaptureMetadataFactory = mockk<DbBotCaptureMetadata.Factory>(relaxed = true),
        ),
    )

    @Test
    fun `captureBotTraffic rejects missing isForceRecordHtml`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(isForceRecordHtml = null))
        }.isBadRequest("isForceRecordHtml is required")
    }

    @Test
    fun `captureBotTraffic rejects missing url`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(url = null))
        }.isBadRequest("url is required")
    }

    @Test
    fun `captureBotTraffic rejects blank url`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(url = "  "))
        }.isBadRequest("url is required")
    }

    @Test
    fun `captureBotTraffic rejects missing httpStatusCode`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(httpStatusCode = null))
        }.isBadRequest("httpStatusCode is required")
    }

    @Test
    fun `captureBotTraffic rejects missing htmlSizeMb`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(htmlSizeMb = null))
        }.isBadRequest("htmlSizeMb is required")
    }

    @Test
    fun `captureBotTraffic rejects negative htmlSizeMb so it cannot skew the dashboard`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(htmlSizeMb = -1.0))
        }.isBadRequest()
    }

    @Test
    fun `captureBotTraffic rejects non-null html when htmlSizeMb is over the max`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(htmlSizeMb = MAX_CAPTURE_SIZE_MB + 1))
        }.isBadRequest("passed in html should be null if the size is over $MAX_CAPTURE_SIZE_MB")
    }

    @Test
    fun `captureBotTraffic rejects missing html when htmlSizeMb is within the limit`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(html = null))
        }.isBadRequest("Must pass in valid html when size is less than $MAX_CAPTURE_SIZE_MB")
    }

    @Test
    fun `captureBotTraffic rejects blank html when htmlSizeMb is within the limit`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(html = "   "))
        }.isBadRequest("Must pass in valid html when size is less than $MAX_CAPTURE_SIZE_MB")
    }

    @Test
    fun `captureBotTraffic rejects missing capturedAtUnixEpochSeconds`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(capturedAtUnixEpochSeconds = null))
        }.isBadRequest("capturedAtUnixEpochSeconds is required")
    }

    @Test
    fun `captureBotTraffic rejects missing userAgent`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(userAgent = null))
        }.isBadRequest("userAgent is required")
    }

    @Test
    fun `captureBotTraffic rejects missing timeToFirstByteMs`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(timeToFirstByteMs = null))
        }.isBadRequest("timeToFirstByteMs is required")
    }

    @Test
    fun `captureBotTraffic rejects missing htmlCompletedMs`() {
        assertThatThrownBy {
            action.captureBotTraffic(validRequest().copy(htmlCompletedMs = null))
        }.isBadRequest("htmlCompletedMs is required")
    }

    private fun validRequest(): CaptureBotTrafficRequest {
        return CaptureBotTrafficRequest(
            url = "https://www.faire.com/product/p_test",
            httpStatusCode = 200,
            htmlSizeMb = 1.5,
            html = "<html><body>test</body></html>",
            capturedAtUnixEpochSeconds = 1786024800L,
            userAgent = "Googlebot/2.1",
            timeToFirstByteMs = 120L,
            htmlCompletedMs = 450L,
            isForceRecordHtml = false,
        )
    }
}
