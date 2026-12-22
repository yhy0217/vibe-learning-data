package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.BulkProductImportRunMigratingEvent
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * A single brand catalog upload. Replicated one-way from the monolith's `bulk_product_import_runs` table via
 * [BulkProductImportRunMigratingEvent] until the bulk import/export cutover; the monolith is the source of truth and
 * this copy is kept in sync by [sync]. The brand catalog update requisition it may belong to remains owned by the
 * monolith and is referenced by token only.
 */
@YawnEntity
@Entity
@Table(name = "bulk_product_import_runs")
@LoggedEntity
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsBulkProductImportRun :
    DbTimestampedEntity,
    DbExposedEntity<BULK_PRODUCT_IMPORT_RUN>,
    DbReplicatedEntity<BulkProductImportRunMigratingEvent>,
    SerializableForHibernateBugHHH7668 {

    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsBulkProductImportRun>
        protected set

    @JpaId
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BULK_PRODUCT_IMPORT_RUN>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "document_id")
    lateinit var documentId: String
        protected set

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "user_token")
    var userToken: Token<USER>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var status: ImportStatus

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: ImportType
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var mode: Mode? = null

    val resolvedMode: Mode
        get() = mode ?: if (type == VALIDATION_ONLY) DRY_RUN else COMMIT

    @Column(name = "batch_operation_token")
    var batchOperationToken: Token<BATCH_OPERATION>? = null

    @Column(name = "uploaded_image_count")
    var uploadedImageCount: Long = 0

    @Column(name = "products_to_process_count")
    var productsToProcessCount: Long? = null

    @Column(name = "linesheet_type")
    @Enumerated(EnumType.STRING)
    lateinit var linesheetType: LinesheetConfigType
        protected set

    @Column(name = "brand_catalog_update_requisition_token")
    var brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>? = null
        protected set

    @Column(name = "document_token")
    var documentToken: Token<DOCUMENT>? = null
        protected set

    fun updateDocumentId(newDocumentId: String) {
        require(status == ImportStatus.PENDING)
        documentId = newDocumentId
    }

    override fun initialize(session: WriteSession, event: BulkProductImportRunMigratingEvent) {
        id = Id.generate()
    }

    override fun sync(event: BulkProductImportRunMigratingEvent) {
        token = event.token
        brandToken = event.brandToken
        documentId = event.documentId
        userToken = event.userToken
        batchOperationToken = event.batchOperationToken
        status = event.status
        type = event.type
        mode = event.mode
        uploadedImageCount = event.uploadedImageCount
        productsToProcessCount = event.productsToProcessCount
        linesheetType = event.linesheetType
        brandCatalogUpdateRequisitionToken = event.brandCatalogUpdateRequisitionToken
        documentToken = event.documentToken
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        token: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
        documentId: String,
        userToken: Token<USER>,
        type: ImportType,
        batchOperationToken: Token<BATCH_OPERATION>?,
        linesheetType: LinesheetConfigType,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        documentToken: Token<DOCUMENT>?,
        mode: Mode?,
    ) : super() {
        this.id = Id.generate()
        this.token = token
        this.brandToken = brandToken
        this.documentId = documentId
        this.userToken = userToken
        this.status = ImportStatus.PENDING
        this.type = type
        this.batchOperationToken = batchOperationToken
        this.linesheetType = linesheetType
        this.brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken
        this.documentToken = documentToken
        this.mode = mode
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            token: Token<BULK_PRODUCT_IMPORT_RUN>,
            brandToken: Token<BRAND>,
            documentId: String,
            userToken: Token<USER>,
            type: ImportType,
            batchOperationToken: Token<BATCH_OPERATION>? = null,
            linesheetType: LinesheetConfigType = LinesheetConfigType.FAIRE_LINESHEET,
            brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>? = null,
            documentToken: Token<DOCUMENT>? = null,
            mode: Mode? = null,
        ): DbCatalogsBulkProductImportRun {
            return session.save(
                DbCatalogsBulkProductImportRun(
                    token = token,
                    brandToken = brandToken,
                    documentId = documentId,
                    userToken = userToken,
                    type = type,
                    batchOperationToken = batchOperationToken,
                    linesheetType = linesheetType,
                    brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
                    documentToken = documentToken,
                    mode = mode,
                ),
            )
        }
    }
}
