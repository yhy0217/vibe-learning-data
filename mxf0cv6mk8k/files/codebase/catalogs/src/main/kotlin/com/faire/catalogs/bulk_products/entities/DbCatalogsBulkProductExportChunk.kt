package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.BulkProductExportChunkMigratingEvent
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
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
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Id as JpaId

/**
 * One partition of a large asynchronous catalog export, tracked so the chunks can be reassembled into a single
 * spreadsheet once every chunk has been written to S3.
 */
@YawnEntity
@Entity
@Table(name = "bulk_product_export_chunks")
@Immutable
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "CG-5709",
    exceptionReason = """
        Replicated one-way from the monolith until the bulk import/export cutover; catalogs write paths get no
        traffic before then. Remove together with DbReplicatedEntity at cutover.
        """,
)
class DbCatalogsBulkProductExportChunk :
    DbTimestampedEntity,
    DbReplicatedEntity<BulkProductExportChunkMigratingEvent> {

    @JpaId
    override lateinit var id: Id<DbCatalogsBulkProductExportChunk>
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Column(name = "batch_operation_token")
    lateinit var batchOperationToken: Token<BATCH_OPERATION>
        protected set

    @Column(name = "batch_operation_item_token")
    lateinit var batchOperationItemToken: String
        protected set

    @Column(name = "starting_key")
    lateinit var startingKey: String
        protected set

    @Column(name = "ending_key")
    lateinit var endingKey: String
        protected set

    @Column(name = "chunk_number")
    var chunkNumber: Int = 0
        protected set

    @Column(name = "document_id")
    lateinit var documentId: String
        protected set

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "user_token")
    var userToken: Token<USER>? = null
        protected set

    override fun initialize(session: WriteSession, event: BulkProductExportChunkMigratingEvent) {
        id = Id.of(event.id)
    }

    override fun sync(event: BulkProductExportChunkMigratingEvent) {
        batchOperationToken = event.batchOperationToken
        batchOperationItemToken = event.batchOperationItemToken
        startingKey = event.startingKey
        endingKey = event.endingKey
        chunkNumber = event.chunkNumber
        documentId = event.documentId
        brandToken = event.brandToken
        userToken = event.userToken
        createdAt = event.createdAtMillis.toDateTime()
    }

    internal constructor(
        batchOperationToken: Token<BATCH_OPERATION>,
        batchOperationItemToken: String,
        startingKey: String,
        endingKey: String,
        chunkNumber: Int,
        documentId: String,
        brandToken: Token<BRAND>,
        userToken: Token<USER>?,
    ) : super() {
        this.id = Id.generate()
        this.batchOperationToken = batchOperationToken
        this.batchOperationItemToken = batchOperationItemToken
        this.startingKey = startingKey
        this.endingKey = endingKey
        this.chunkNumber = chunkNumber
        this.documentId = documentId
        this.brandToken = brandToken
        this.userToken = userToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            batchOperationToken: Token<BATCH_OPERATION>,
            batchOperationItemToken: String,
            startingKey: String,
            endingKey: String,
            chunkNumber: Int,
            documentId: String,
            brandToken: Token<BRAND>,
            userToken: Token<USER>?,
        ): DbCatalogsBulkProductExportChunk {
            return session.save(
                DbCatalogsBulkProductExportChunk(
                    batchOperationToken = batchOperationToken,
                    batchOperationItemToken = batchOperationItemToken,
                    startingKey = startingKey,
                    endingKey = endingKey,
                    chunkNumber = chunkNumber,
                    documentId = documentId,
                    brandToken = brandToken,
                    userToken = userToken,
                ),
            )
        }
    }
}
