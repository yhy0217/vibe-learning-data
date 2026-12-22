package com.faire.catalogs.persistence.bulk_editor.entities

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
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
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * One row per filter-based bulk-edit request. Tracks filter resolution and item-job fan-out
 * only: paging through products matching the captured [filters] and enqueuing one
 * `ProductBatchUpdateItemJob` per match.
 *
 * Terminal status here means every matching product's item job was enqueued, not that the
 * per-product edits were applied. For per-product progress and results, query
 * `DbBatchOperation` / `DbBatchOperationItem` — those are the source of truth for what
 * actually landed in the database. Polling callers that want user-visible "is my bulk edit
 * done" progress must use those tables, not this one.
 *
 * [filters] and [productCreationSource] are captured at request time because the fan-out runs
 * on a background worker with no HTTP session. [lastEnqueuedProductToken] checkpoints after
 * each published page so a retried or redelivered run resumes by [batchOperationToken] alone,
 * bounding re-work to one page.
 */
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
@YawnEntity
@Entity
@Table(name = "bulk_edit_filter_resolution")
class DbBulkEditFilterResolution : DbTimestampedEntity {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBulkEditFilterResolution>
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var batchOperationToken: Token<BATCH_OPERATION>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var resolutionStatus: ResolutionStatus = ResolutionStatus.RESOLVING
        protected set

    /** Last matched product token whose `ProductBatchUpdateItemJob` was published to SQS. */
    @Column(nullable = true)
    var lastEnqueuedProductToken: Token<PRODUCT>? = null
        protected set

    /** Wire-encoded `BrandProductsFilterRequest` from the original request. */
    @Column(updatable = false, nullable = false)
    lateinit var filters: ByteArray
        protected set

    /**
     * Wire-encoded `ProductCreationSource`. Persisted because the async job has no live HTTP
     * session to reconstruct the requester's attribution from at fan-out time.
     */
    @Column(updatable = false, nullable = false)
    lateinit var productCreationSource: ByteArray
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    private constructor(
        batchOperationToken: Token<BATCH_OPERATION>,
        brandToken: Token<BRAND>,
        filters: ByteArray,
        productCreationSource: ByteArray,
    ) : super() {
        id = Id.generate()
        this.batchOperationToken = batchOperationToken
        this.brandToken = brandToken
        this.filters = filters
        this.productCreationSource = productCreationSource
    }

    /** Transitions RESOLVING → PROCESSING. */
    fun startProcessing() {
        check(resolutionStatus == ResolutionStatus.RESOLVING) {
            "startProcessing called from unexpected state: $resolutionStatus"
        }
        resolutionStatus = ResolutionStatus.PROCESSING
    }

    /** Records the last product token whose item jobs were published. */
    fun checkpointLastEnqueuedProductToken(cursor: Token<PRODUCT>) {
        check(resolutionStatus == ResolutionStatus.PROCESSING) {
            "checkpointLastEnqueuedProductToken called from unexpected state: $resolutionStatus"
        }
        lastEnqueuedProductToken = cursor
    }

    /** Transitions PROCESSING → COMPLETED once the keyset scan is exhausted. */
    fun complete() {
        check(resolutionStatus == ResolutionStatus.PROCESSING) {
            "complete called from unexpected state: $resolutionStatus"
        }
        resolutionStatus = ResolutionStatus.COMPLETED
    }

    /** Terminal-failure from any non-terminal state, so the job can fail fast mid-scan. */
    fun markResolutionFailed() {
        check(resolutionStatus == ResolutionStatus.RESOLVING || resolutionStatus == ResolutionStatus.PROCESSING) {
            "markResolutionFailed called from unexpected state: $resolutionStatus"
        }
        resolutionStatus = ResolutionStatus.RESOLUTION_FAILED
    }

    enum class ResolutionStatus {
        RESOLVING,
        PROCESSING,
        COMPLETED,
        RESOLUTION_FAILED,
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            batchOperationToken: Token<BATCH_OPERATION>,
            brandToken: Token<BRAND>,
            filters: ByteArray,
            productCreationSource: ByteArray,
        ): DbBulkEditFilterResolution {
            return session.save(
                DbBulkEditFilterResolution(
                    batchOperationToken = batchOperationToken,
                    brandToken = brandToken,
                    filters = filters,
                    productCreationSource = productCreationSource,
                ),
            )
        }
    }
}
