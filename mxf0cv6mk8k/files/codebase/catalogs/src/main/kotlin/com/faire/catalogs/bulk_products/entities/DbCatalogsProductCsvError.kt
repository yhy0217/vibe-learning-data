package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.ProductCsvErrorMigratingEvent
import com.faire.common.abbreviate
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCsvError
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Id as JpaId

/**
 * A validation or import failure on one cell or row of an admin product-CSV upload, surfaced in the error report
 * emailed back to the uploader.
 */
private const val MAX_DESCRIPTION_LENGTH = 255
private const val MAX_COLUMN_HEADER_LENGTH = 100

private val DEPRECATED_TYPES = setOf(
    ProductCsvError.Type.valueOf("MISSING_CATEGORIES"),
    ProductCsvError.Type.valueOf("INVALID_CATEGORY"),
)

@YawnEntity
@Entity
@Table(name = "product_csv_errors")
@Immutable
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsProductCsvError :
    DbTimestampedEntity,
    DbReplicatedEntity<ProductCsvErrorMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsProductCsvError>
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "status_id")
    lateinit var status: DbCatalogsProductCsvImportJobStatus
        protected set

    @Column(name = "status_id", updatable = false, insertable = false)
    lateinit var statusId: Id<DbCatalogsProductCsvImportJobStatus>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductCsvError.Type
        protected set

    @Column
    lateinit var description: String
        protected set

    @Column(name = "\"row_number\"")
    var rowNumber: Long? = null
        protected set

    @Column(name = "column_number")
    var columnNumber: Long? = null
        protected set

    @Column(name = "cell_contents")
    var cellContents: String? = null
        protected set

    @Column(name = "column_header")
    var columnHeader: String? = null
        protected set

    override fun initialize(session: WriteSession, event: ProductCsvErrorMigratingEvent) {
        id = Id.of(event.id)
        status = checkNotNull(session.get(DbCatalogsProductCsvImportJobStatus::class, Id.of(event.statusId))) {
            "Product CSV import status ${event.statusId} must be replicated before its error ${event.id}"
        }
        statusId = status.id
    }

    override fun sync(event: ProductCsvErrorMigratingEvent) {
        type = event.type
        description = event.description
        rowNumber = event.rowNumber
        columnNumber = event.columnNumber
        cellContents = event.cellContents
        columnHeader = event.columnHeader
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        status: DbCatalogsProductCsvImportJobStatus,
        type: ProductCsvError.Type,
        description: String,
        rowNumber: Long?,
        columnNumber: Long?,
        cellContents: String?,
        columnHeader: String?,
    ) : super() {
        this.id = Id.generate()
        this.status = status
        this.statusId = status.id
        this.type = type
        this.description = description.abbreviate(MAX_DESCRIPTION_LENGTH)
        this.rowNumber = rowNumber
        this.columnNumber = columnNumber
        this.cellContents = cellContents
        this.columnHeader = columnHeader?.abbreviate(MAX_COLUMN_HEADER_LENGTH)
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            status: DbCatalogsProductCsvImportJobStatus,
            type: ProductCsvError.Type,
            description: String,
            rowNumber: Long? = null,
            columnNumber: Long? = null,
            cellContents: String? = null,
            columnHeader: String? = null,
        ): DbCatalogsProductCsvError {
            require(type !in DEPRECATED_TYPES) {
                "ProductCsvError.Type.$type is deprecated and must not be used for new errors."
            }

            return session.save(
                DbCatalogsProductCsvError(
                    status = status,
                    type = type,
                    description = description,
                    rowNumber = rowNumber,
                    columnNumber = columnNumber,
                    cellContents = cellContents,
                    columnHeader = columnHeader,
                ),
            )
        }
    }
}
