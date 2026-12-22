package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.BulkProductImportRunOverviewMigratingEvent
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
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
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

/**
 * Per-run rollup of what an import did, rendered in the brand portal once the run completes.
 */
@YawnEntity
@Entity
@Table(name = "bulk_product_import_run_overviews")
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsBulkProductImportRunOverview :
    DbTimestampedEntity,
    DbReplicatedEntity<BulkProductImportRunOverviewMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsBulkProductImportRunOverview>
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

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bulk_product_import_run_token", referencedColumnName = "token", nullable = false)
    lateinit var bulkProductImportRun: DbCatalogsBulkProductImportRun
        protected set

    @Column(name = "file_is_invalid")
    var fileIsInvalid: Boolean = false
        protected set

    @Column(name = "products_created_count")
    var productsCreatedCount: Long = 0
        protected set

    @Column(name = "products_draft_created_count")
    var productsDraftCreatedCount: Long = 0
        protected set

    @Column(name = "products_updated_count")
    var productsUpdatedCount: Long = 0
        protected set

    @Column(name = "products_unchanged_count")
    var productsUnchangedCount: Long = 0
        protected set

    @Column(name = "products_with_errors_count")
    var productsWithErrorsCount: Long = 0
        protected set

    @Column(name = "products_deleted_count")
    var productsDeletedCount: Long = 0
        protected set

    @Column(name = "products_with_warnings_count")
    var productsWithWarningsCount: Long = 0
        protected set

    @Column(name = "products_with_quality_issues_count")
    var productsWithQualityIssuesCount: Long = 0
        protected set

    override fun initialize(session: WriteSession, event: BulkProductImportRunOverviewMigratingEvent) {
        id = Id.of(event.id)
        bulkProductImportRun = checkNotNull(
            CatalogsBulkProductImportRunQueries.findByTokenOrNull(session, event.bulkProductImportRunToken),
        ) { "Run ${event.bulkProductImportRunToken} must be replicated before its overview ${event.id}" }
    }

    override fun sync(event: BulkProductImportRunOverviewMigratingEvent) {
        fileIsInvalid = event.fileIsInvalid
        productsCreatedCount = event.productsCreatedCount
        productsDraftCreatedCount = event.productsDraftCreatedCount
        productsUpdatedCount = event.productsUpdatedCount
        productsUnchangedCount = event.productsUnchangedCount
        productsWithErrorsCount = event.productsWithErrorsCount
        productsDeletedCount = event.productsDeletedCount
        productsWithWarningsCount = event.productsWithWarningsCount
        productsWithQualityIssuesCount = event.productsWithQualityIssuesCount
        deleted = event.deleted
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        bulkProductImportRun: DbCatalogsBulkProductImportRun,
        fileIsInvalid: Boolean,
        productsCreatedCount: Long,
        productsDraftCreatedCount: Long,
        productsUpdatedCount: Long,
        productsUnchangedCount: Long,
        productsWithErrorsCount: Long,
        productsDeletedCount: Long,
        productsWithWarningsCount: Long,
        productsWithQualityIssuesCount: Long,
    ) : super() {
        this.id = Id.generate()
        this.bulkProductImportRun = bulkProductImportRun
        this.fileIsInvalid = fileIsInvalid
        this.productsCreatedCount = productsCreatedCount
        this.productsDraftCreatedCount = productsDraftCreatedCount
        this.productsUpdatedCount = productsUpdatedCount
        this.productsUnchangedCount = productsUnchangedCount
        this.productsWithErrorsCount = productsWithErrorsCount
        this.productsDeletedCount = productsDeletedCount
        this.productsWithWarningsCount = productsWithWarningsCount
        this.productsWithQualityIssuesCount = productsWithQualityIssuesCount
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            bulkProductImportRun: DbCatalogsBulkProductImportRun,
            fileIsInvalid: Boolean,
            productsCreatedCount: Long,
            productsDraftCreatedCount: Long,
            productsUpdatedCount: Long,
            productsUnchangedCount: Long,
            productsWithErrorsCount: Long,
            productsDeletedCount: Long,
            productsWithWarningsCount: Long,
            productsWithQualityIssuesCount: Long,
        ): DbCatalogsBulkProductImportRunOverview {
            return session.save(
                DbCatalogsBulkProductImportRunOverview(
                    bulkProductImportRun = bulkProductImportRun,
                    fileIsInvalid = fileIsInvalid,
                    productsCreatedCount = productsCreatedCount,
                    productsDraftCreatedCount = productsDraftCreatedCount,
                    productsUpdatedCount = productsUpdatedCount,
                    productsUnchangedCount = productsUnchangedCount,
                    productsWithErrorsCount = productsWithErrorsCount,
                    productsDeletedCount = productsDeletedCount,
                    productsWithWarningsCount = productsWithWarningsCount,
                    productsWithQualityIssuesCount = productsWithQualityIssuesCount,
                ),
            )
        }
    }
}
