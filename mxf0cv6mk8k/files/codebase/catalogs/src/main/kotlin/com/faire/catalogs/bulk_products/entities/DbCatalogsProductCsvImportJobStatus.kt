package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.ProductCsvImportJobStatusMigratingEvent
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.replicated.entities.DbCatalogUser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CSV_IMPORT_JOB_STATUS
import com.faire.common.toDateTime
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCsvImportJobStatus.ResultType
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
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * One admin product-CSV upload: the file, who uploaded it, and the aggregate outcome once every row-level job has
 * finished.
 */
@YawnEntity
@Entity
@Table(name = "product_csv_import_job_statuses")
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsProductCsvImportJobStatus internal constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductCsvImportJobStatusMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsProductCsvImportJobStatus>
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Column(nullable = true)
    var token: Token<PRODUCT_CSV_IMPORT_JOB_STATUS>? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    /**
     * Held as the raw id rather than an association: `brand_id` is a numeric id, but catalogs'
     * [DbCatalogBrand] is keyed by token, so a `_ToOne` join here could only be a non-primary-key join.
     */
    @Column(name = "brand_id")
    lateinit var brandId: Id<DbCatalogBrand>
        protected set

    @Column(name = "file_name")
    lateinit var fileName: String
        protected set

    /** See [brandId]: `user_id` is a numeric id and [DbCatalogUser] is keyed by token. */
    @Column(name = "user_id")
    lateinit var userId: Id<DbCatalogUser>
        protected set

    @Column(name = "started_at")
    var startedAt: DateTime? = null

    @Column(name = "completed_at")
    var completedAt: DateTime? = null

    @Column(name = "result_type")
    @Enumerated(EnumType.STRING)
    var resultType: ResultType? = null

    @Column(name = "success_count")
    var successCount: Long? = null

    @Column(name = "failure_count")
    var failureCount: Long? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "status_id")
    var jobs: MutableList<DbCatalogsProductCsvImportJob> = mutableListOf()

    @OneToMany(fetch = FetchType.EAGER, targetEntity = DbCatalogsProductCsvError::class)
    @JoinColumn(name = "status_id")
    lateinit var errors: List<DbCatalogsProductCsvError>
        protected set

    fun canBeCompleted(): Boolean {
        return completedAt == null && jobs.all { it.isCompleted() }
    }

    override fun initialize(session: WriteSession, event: ProductCsvImportJobStatusMigratingEvent) {
        id = Id.of(event.id)
        brandId = checkNotNull(session.getByToken(DbCatalogBrand::class, event.brandToken)) {
            "Brand ${event.brandToken} must be replicated before product CSV import status ${event.id}"
        }.id
        userId = checkNotNull(session.getByToken(DbCatalogUser::class, event.userToken)) {
            "User ${event.userToken} must be replicated before product CSV import status ${event.id}"
        }.id
        errors = listOf()
    }

    override fun sync(event: ProductCsvImportJobStatusMigratingEvent) {
        token = event.token
        fileName = event.fileName
        startedAt = event.startedAtMillis?.toDateTime()
        completedAt = event.completedAtMillis?.toDateTime()
        resultType = event.resultType
        successCount = event.successCount
        failureCount = event.failureCount
        createdAt = event.createdAtMillis.toDateTime()
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            token: Token<PRODUCT_CSV_IMPORT_JOB_STATUS>,
            brand: DbCatalogBrand,
            user: DbCatalogUser,
            fileName: String,
        ): DbCatalogsProductCsvImportJobStatus {
            return DbCatalogsProductCsvImportJobStatus().apply {
                this.id = Id.generate()
                this.token = token
                this.brandId = brand.id
                this.userId = user.id
                this.fileName = fileName
                this.errors = listOf()
                session.save(this)
            }
        }
    }
}
