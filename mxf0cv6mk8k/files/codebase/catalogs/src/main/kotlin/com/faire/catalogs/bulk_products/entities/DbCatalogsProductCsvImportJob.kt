package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.ProductCsvImportJobMigratingEvent
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CSV_IMPORT_JOB
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * One row of an admin product-CSV upload, tracked separately so a single bad row does not fail the whole file.
 */
@YawnEntity
@Entity
@Table(name = "product_csv_import_jobs")
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsProductCsvImportJob :
    DbTimestampedEntity,
    DbReplicatedEntity<ProductCsvImportJobMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsProductCsvImportJob>
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Column(nullable = true)
    var token: Token<PRODUCT_CSV_IMPORT_JOB>? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "status_id")
    lateinit var status: DbCatalogsProductCsvImportJobStatus
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var state: State = State.NOT_STARTED

    @Column(name = "completed_at")
    var completedAt: DateTime? = null

    /**
     * Held as the raw id rather than an association: `product_id` is a numeric id, but catalogs'
     * [DbCatalogProduct] is keyed by token, so a `_ToOne` join here could only be a non-primary-key join.
     */
    @Column(name = "product_id")
    var productId: Id<DbCatalogProduct>? = null

    fun isCompleted(): Boolean {
        return state in arrayOf(State.COMPLETED, State.FAILED)
    }

    enum class State {
        NOT_STARTED,
        PRODUCT_UPLOADED,
        COMPLETED,
        FAILED,
    }

    override fun initialize(session: WriteSession, event: ProductCsvImportJobMigratingEvent) {
        id = Id.of(event.id)
        status = checkNotNull(session.get(DbCatalogsProductCsvImportJobStatus::class, Id.of(event.statusId))) {
            "Product CSV import status ${event.statusId} must be replicated before its job ${event.id}"
        }
    }

    override fun sync(event: ProductCsvImportJobMigratingEvent) {
        token = event.token
        state = State.valueOf(event.state)
        completedAt = event.completedAtMillis?.toDateTime()
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        token: Token<PRODUCT_CSV_IMPORT_JOB>,
        status: DbCatalogsProductCsvImportJobStatus,
    ) : super() {
        this.id = Id.generate()
        this.token = token
        this.status = status
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            token: Token<PRODUCT_CSV_IMPORT_JOB>,
            status: DbCatalogsProductCsvImportJobStatus,
        ): DbCatalogsProductCsvImportJob {
            return session.save(
                DbCatalogsProductCsvImportJob(
                    token = token,
                    status = status,
                ),
            )
        }
    }
}
