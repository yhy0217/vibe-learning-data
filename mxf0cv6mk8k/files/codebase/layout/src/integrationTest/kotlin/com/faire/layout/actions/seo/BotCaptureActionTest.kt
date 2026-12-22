package com.faire.layout.actions.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.actions.seo.BotCaptureRequestValidator.MAX_HTML_CHARS
import com.faire.layout.persistence.DbBotCaptureMetadata
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.seo.EmptyHtmlReasonEnum.EmptyHtmlReason
import com.faire.layout.users.WebProxyVisitorServiceTester
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.persistence.toId
import com.faire.seo.metrics.RobotMetaTagPageType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class BotCaptureActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var webProxyVisitorServiceTester: WebProxyVisitorServiceTester

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `captureBotTraffic persists metadata and uploads the html for a valid capture`() {
        val response = webProxyVisitorServiceTester.captureBotTraffic(validRequest())

        assertThat(response.isCaptureMetadataSuccessful).isTrue()
        assertThat(response.isCaptureHtmlSuccessful).isTrue()
        assertThat(response.emptyHtmlReason).isNull()

        val id = requireNotNull(response.metadataUniqueId).toId<DbBotCaptureMetadata>()
        val savedMetadata = requireNotNull(
            transactor.callPrimaryReadOnly { session -> session.get<DbBotCaptureMetadata>(id) },
        )
        assertThat(savedMetadata.url).isEqualTo("https://www.faire.com/product/p_test")
        assertThat(savedMetadata.pageType).isEqualTo(RobotMetaTagPageType.PRODUCT)
        assertThat(savedMetadata.botName).isEqualTo("googlebot")
        assertThat(savedMetadata.httpStatusCode).isEqualTo(200)
        assertThat(savedMetadata.htmlSizeMb).isEqualTo(1.5)
        assertThat(savedMetadata.timeToFirstByteMs).isEqualTo(120L)
        assertThat(savedMetadata.htmlCompletedMs).isEqualTo(450L)
        assertThat(savedMetadata.capturedAt.millis).isEqualTo(1786024800L * 1000)
        assertThat(savedMetadata.isForceRecordHtml).isFalse()
        assertThat(savedMetadata.emptyHtmlReason).isNull()
        assertThat(savedMetadata.s3ObjectKey)
            .isEqualTo("temp-deleted-after-30-days/bot-capture/googlebot/${savedMetadata.id.longValue()}_product_googlebot.html")
    }

    @Test
    fun `captureBotTraffic records metadata without an s3 object key when the html is over the size limit`() {
        val response = webProxyVisitorServiceTester.captureBotTraffic(
            validRequest().copy(htmlSizeMb = 6.0, html = null),
        )

        assertThat(response.isCaptureMetadataSuccessful).isTrue()
        assertThat(response.isCaptureHtmlSuccessful).isFalse()
        assertThat(response.emptyHtmlReason).isEqualTo(EmptyHtmlReason.OVER_SIZE_LIMIT)

        val id = requireNotNull(response.metadataUniqueId).toId<DbBotCaptureMetadata>()
        val saved = requireNotNull(
            transactor.callPrimaryReadOnly { session -> session.get<DbBotCaptureMetadata>(id) },
        )
        assertThat(saved.emptyHtmlReason).isEqualTo(EmptyHtmlReason.OVER_SIZE_LIMIT)
        assertThat(saved.s3ObjectKey).isNull()
    }

    @Test
    fun `captureBotTraffic records metadata without an s3 object key when the html is over the character limit`() {
        val response = webProxyVisitorServiceTester.captureBotTraffic(
            validRequest().copy(html = "a".repeat(MAX_HTML_CHARS + 1)),
        )

        assertThat(response.isCaptureMetadataSuccessful).isTrue()
        assertThat(response.isCaptureHtmlSuccessful).isFalse()
        assertThat(response.emptyHtmlReason).isEqualTo(EmptyHtmlReason.OVER_CHARACTER_LIMIT)

        val id = requireNotNull(response.metadataUniqueId).toId<DbBotCaptureMetadata>()
        val saved = requireNotNull(
            transactor.callPrimaryReadOnly { session -> session.get<DbBotCaptureMetadata>(id) },
        )
        assertThat(saved.emptyHtmlReason).isEqualTo(EmptyHtmlReason.OVER_CHARACTER_LIMIT)
        assertThat(saved.s3ObjectKey).isNull()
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
