package com.faire.layout.actions.seo

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbBotCaptureMetadata
import com.faire.layout.seo.CaptureBotTrafficRequest
import com.faire.layout.users.AdminUserTester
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
internal class AdminBotCaptureActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    private val adminUserTester by lazy {
        adminUserTesterFactory.create().apply { setCapability(CapabilityEnum.CAPTURE_BOT_TRAFFIC) }
    }

    @Test
    fun `captureBotTraffic persists metadata and uploads the html for an admin caller`() {
        val response = adminUserTester.captureBotTraffic(validRequest())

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
        assertThat(savedMetadata.s3ObjectKey)
            .isEqualTo("temp-deleted-after-30-days/bot-capture/googlebot/${savedMetadata.id.longValue()}_product_googlebot.html")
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
