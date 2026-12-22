package com.faire.layout.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.seo.EmptyHtmlReasonEnum.EmptyHtmlReason
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.seo.metrics.RobotMetaTagPageType
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.SEO)
@Entity
@Table(name = "bot_capture_metadata")
internal class DbBotCaptureMetadata : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbBotCaptureMetadata>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var url: String
        protected set

    @Column(name = "page_type", nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var pageType: RobotMetaTagPageType
        protected set

    @Column(name = "user_agent", nullable = false)
    lateinit var userAgent: String
        protected set

    @Column(name = "bot_name")
    var botName: String? = null
        protected set

    @Column(name = "http_status_code", nullable = false)
    var httpStatusCode: Int = 0
        protected set

    @Column(name = "html_size_mb", nullable = false)
    var htmlSizeMb: Double = 0.0
        protected set

    @Column(name = "time_to_first_byte_ms", nullable = false)
    var timeToFirstByteMs: Long = 0
        protected set

    @Column(name = "html_completed_ms", nullable = false)
    var htmlCompletedMs: Long = 0
        protected set

    @Column(name = "captured_at", nullable = false)
    lateinit var capturedAt: DateTime
        protected set

    @Column(name = "is_force_record_html", nullable = false)
    var isForceRecordHtml: Boolean = false
        protected set

    @Column(name = "empty_html_reason")
    @Enumerated(EnumType.STRING)
    var emptyHtmlReason: EmptyHtmlReason? = null
        protected set

    @Column(name = "s3_object_key")
    var s3ObjectKey: String? = null
        protected set

    private constructor(
        id: Id<DbBotCaptureMetadata>,
        url: String,
        pageType: RobotMetaTagPageType,
        userAgent: String,
        botName: String?,
        httpStatusCode: Int,
        htmlSizeMb: Double,
        timeToFirstByteMs: Long,
        htmlCompletedMs: Long,
        capturedAt: DateTime,
        isForceRecordHtml: Boolean,
        emptyHtmlReason: EmptyHtmlReason?,
        s3ObjectKey: String?,
    ) : super() {
        this.id = id
        this.url = url
        this.pageType = pageType
        this.userAgent = userAgent
        this.botName = botName
        this.httpStatusCode = httpStatusCode
        this.htmlSizeMb = htmlSizeMb
        this.timeToFirstByteMs = timeToFirstByteMs
        this.htmlCompletedMs = htmlCompletedMs
        this.capturedAt = capturedAt
        this.isForceRecordHtml = isForceRecordHtml
        this.emptyHtmlReason = emptyHtmlReason
        this.s3ObjectKey = s3ObjectKey
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            id: Id<DbBotCaptureMetadata>,
            url: String,
            pageType: RobotMetaTagPageType,
            userAgent: String,
            httpStatusCode: Int,
            htmlSizeMb: Double,
            timeToFirstByteMs: Long,
            htmlCompletedMs: Long,
            capturedAt: DateTime,
            isForceRecordHtml: Boolean,
            botName: String? = null,
            emptyHtmlReason: EmptyHtmlReason? = null,
            s3ObjectKey: String? = null,
        ): DbBotCaptureMetadata {
            return session.save(
                DbBotCaptureMetadata(
                    id = id,
                    url = url,
                    pageType = pageType,
                    userAgent = userAgent,
                    botName = botName,
                    httpStatusCode = httpStatusCode,
                    htmlSizeMb = htmlSizeMb,
                    timeToFirstByteMs = timeToFirstByteMs,
                    htmlCompletedMs = htmlCompletedMs,
                    capturedAt = capturedAt,
                    isForceRecordHtml = isForceRecordHtml,
                    emptyHtmlReason = emptyHtmlReason,
                    s3ObjectKey = s3ObjectKey,
                ),
            )
        }
    }
}
