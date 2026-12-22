package com.faire.layout.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.seo.EmptyHtmlReasonEnum.EmptyHtmlReason
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.seo.metrics.RobotMetaTagPageType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class DbBotCaptureMetadataTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbBotCaptureMetadata.Factory

    @Test
    fun `create persists all bot capture metadata fields`() {
        val capturedAt = DateTime(2026, 1, 2, 3, 4, 5, DateTimeZone.UTC)
        val id = Id.generate<DbBotCaptureMetadata>()
        val s3ObjectKey = "temp-deleted-after-30-days/bot-capture/googlebot/${id.longValue()}_product_googlebot.html"
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                id = id,
                url = "https://www.faire.com/product/p_test",
                pageType = RobotMetaTagPageType.PRODUCT,
                userAgent = "Googlebot/2.1",
                httpStatusCode = 200,
                htmlSizeMb = 1.5,
                timeToFirstByteMs = 120L,
                htmlCompletedMs = 450L,
                capturedAt = capturedAt,
                isForceRecordHtml = true,
                botName = "googlebot",
                emptyHtmlReason = null,
                s3ObjectKey = s3ObjectKey,
            )
        }

        val saved = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBotCaptureMetadataTable) { row ->
                addEq(row.id, id)
            }.uniqueResult()
        }

        requireNotNull(saved)
        assertThat(saved.url).isEqualTo("https://www.faire.com/product/p_test")
        assertThat(saved.pageType).isEqualTo(RobotMetaTagPageType.PRODUCT)
        assertThat(saved.userAgent).isEqualTo("Googlebot/2.1")
        assertThat(saved.botName).isEqualTo("googlebot")
        assertThat(saved.httpStatusCode).isEqualTo(200)
        assertThat(saved.htmlSizeMb).isEqualTo(1.5)
        assertThat(saved.timeToFirstByteMs).isEqualTo(120L)
        assertThat(saved.htmlCompletedMs).isEqualTo(450L)
        assertThat(saved.capturedAt.millis).isEqualTo(capturedAt.millis)
        assertThat(saved.isForceRecordHtml).isTrue()
        assertThat(saved.emptyHtmlReason).isNull()
        assertThat(saved.s3ObjectKey).isEqualTo(s3ObjectKey)
    }

    @Test
    fun `create leaves optional fields null when omitted`() {
        val id = Id.generate<DbBotCaptureMetadata>()
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                id = id,
                url = "https://www.faire.com/c/candles",
                pageType = RobotMetaTagPageType.CATEGORY,
                userAgent = "Custom Agent 1.0",
                httpStatusCode = 200,
                htmlSizeMb = 6.0,
                timeToFirstByteMs = 90L,
                htmlCompletedMs = 300L,
                capturedAt = DateTime(2026, 2, 3, 4, 5, 6, DateTimeZone.UTC),
                isForceRecordHtml = false,
                emptyHtmlReason = EmptyHtmlReason.OVER_SIZE_LIMIT,
            )
        }

        val saved = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBotCaptureMetadataTable) { row ->
                addEq(row.id, id)
            }.uniqueResult()
        }

        requireNotNull(saved)
        assertThat(saved.botName).isNull()
        assertThat(saved.s3ObjectKey).isNull()
        assertThat(saved.emptyHtmlReason).isEqualTo(EmptyHtmlReason.OVER_SIZE_LIMIT)
    }
}
