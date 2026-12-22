package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.BulkProductImportRunLogMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN_LOG
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportRunLog.DraftOrigin
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

private const val MAX_KEY_LENGTH = 100

/**
 * One row-level outcome of an import run: what happened to a spreadsheet row, and why.
 */
@YawnEntity
@Entity
@Table(name = "bulk_product_import_run_logs")
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsBulkProductImportRunLog :
    DbTimestampedEntity,
    DbReplicatedEntity<BulkProductImportRunLogMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsBulkProductImportRunLog>
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column
    var token: Token<BULK_PRODUCT_IMPORT_RUN_LOG>? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bulk_product_import_run_token", referencedColumnName = "token", nullable = false)
    lateinit var bulkProductImportRun: DbCatalogsBulkProductImportRun
        protected set

    @Column(name = "row_key", length = MAX_KEY_LENGTH)
    var rowKey: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: ImportStatus
        protected set

    @Column(name = "status_message", length = MAX_STATUS_MESSAGE_LENGTH)
    var statusMessage: String? = null
        protected set

    @Column(name = "english_status_message", length = MAX_STATUS_MESSAGE_LENGTH)
    var englishStatusMessage: String? = null
        protected set

    @Column(name = "error_column_identifier", length = MAX_ERROR_COLUMN_IDENTIFIER_LENGTH)
    var errorColumnIdentifier: String? = null
        protected set

    @Column(name = "error_code")
    @Enumerated(EnumType.STRING)
    var errorCode: BulkProductImportIssue.Code? = null
        protected set

    @Column(name = "line_number")
    var rowNumber: Int? = null
        protected set

    @Column(name = "root_entity_action")
    @Enumerated(EnumType.STRING)
    var rootEntityAction: EntityAction? = null
        protected set

    @Column(name = "draft_origin", length = 100)
    @Enumerated(EnumType.STRING)
    var draftOrigin: DraftOrigin? = null
        protected set

    @Column(name = "root_entity_token")
    var rootEntityToken: String? = null
        protected set

    override fun initialize(session: WriteSession, event: BulkProductImportRunLogMigratingEvent) {
        id = Id.of(event.id)
        bulkProductImportRun = checkNotNull(
            CatalogsBulkProductImportRunQueries.findByTokenOrNull(session, event.bulkProductImportRunToken),
        ) { "Run ${event.bulkProductImportRunToken} must be replicated before its log ${event.id}" }
    }

    override fun sync(event: BulkProductImportRunLogMigratingEvent) {
        token = event.token
        rowKey = event.rowKey
        status = event.status
        statusMessage = event.statusMessage
        englishStatusMessage = event.englishStatusMessage
        errorColumnIdentifier = event.errorColumnIdentifier
        errorCode = event.errorCode
        rowNumber = event.rowNumber
        rootEntityAction = event.rootEntityAction
        draftOrigin = event.draftOrigin
        rootEntityToken = event.rootEntityToken
        deleted = event.deleted
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        token: Token<BULK_PRODUCT_IMPORT_RUN_LOG>,
        bulkProductImportRun: DbCatalogsBulkProductImportRun,
        status: ImportStatus,
        rowKey: String?,
        statusMessage: String?,
        englishStatusMessage: String?,
        errorColumnIdentifier: String?,
        errorCode: BulkProductImportIssue.Code?,
        rowNumber: Int?,
        rootEntityAction: EntityAction?,
        draftOrigin: DraftOrigin?,
        rootEntityToken: String?,
    ) : super() {
        this.id = Id.generate()
        this.token = token
        this.bulkProductImportRun = bulkProductImportRun
        this.status = status
        this.rowKey = rowKey?.take(MAX_KEY_LENGTH)
        this.statusMessage = statusMessage?.take(MAX_STATUS_MESSAGE_LENGTH)
        this.englishStatusMessage = englishStatusMessage?.take(MAX_STATUS_MESSAGE_LENGTH)
        this.errorColumnIdentifier = errorColumnIdentifier?.take(MAX_ERROR_COLUMN_IDENTIFIER_LENGTH)
        this.errorCode = errorCode
        this.rowNumber = rowNumber
        this.rootEntityAction = rootEntityAction
        this.draftOrigin = draftOrigin
        this.rootEntityToken = rootEntityToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            token: Token<BULK_PRODUCT_IMPORT_RUN_LOG>,
            bulkProductImportRun: DbCatalogsBulkProductImportRun,
            status: ImportStatus,
            rowKey: String? = null,
            statusMessage: String? = null,
            englishStatusMessage: String? = null,
            errorColumnIdentifier: String? = null,
            errorCode: BulkProductImportIssue.Code? = null,
            rowNumber: Int? = null,
            rootEntityAction: EntityAction? = null,
            draftOrigin: DraftOrigin? = null,
            rootEntityToken: String? = null,
        ): DbCatalogsBulkProductImportRunLog {
            return session.save(
                DbCatalogsBulkProductImportRunLog(
                    token = token,
                    bulkProductImportRun = bulkProductImportRun,
                    status = status,
                    rowKey = rowKey,
                    statusMessage = statusMessage,
                    englishStatusMessage = englishStatusMessage,
                    errorColumnIdentifier = errorColumnIdentifier,
                    errorCode = errorCode,
                    rowNumber = rowNumber,
                    rootEntityAction = rootEntityAction,
                    draftOrigin = draftOrigin,
                    rootEntityToken = rootEntityToken,
                ),
            )
        }
    }

    companion object {
        const val MAX_STATUS_MESSAGE_LENGTH = 1024
        const val MAX_ERROR_COLUMN_IDENTIFIER_LENGTH = 32
    }
}
