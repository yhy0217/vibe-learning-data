package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.EntitySpecificMqJob
import com.faire.core.session.seedMap
import com.faire.localization.CurrentUserEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.Id
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.google.inject.Key

// Job used for processing all the rows belonging to the same product (a chunk) in bulk uploader import
internal interface ChunkImportJob : EntitySpecificMqJob {
    val brandToken: Token<BRAND>
    val runToken: Token<BULK_PRODUCT_IMPORT_RUN>
    val importRunId: Id<DbCatalogsBulkProductImportRun>
    val importType: ImportType
    val documentId: String
    val localeKey: LocaleKey
    val submittedByUserToken: Token<USER>?
    val productCreationSource: ProductCreationSource?
    val batchOperationToken: Token<BATCH_OPERATION>
    val productCsvByteRange: LongRange
    val chunkMetadata: ChunkMetadata
    val assignedImages: List<AssignedImage>?

    override fun currentUserEntity(): CurrentUserEntity {
        return CurrentUserEntity.Brand(brandToken)
    }

    override fun additionalSeedMapEntries(): Map<Key<*>, Any> {
        return localeKey.seedMap()
    }
}

// Used for imports which have more than BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD products
internal data class ProductGroupImportJob(
    override val brandToken: Token<BRAND>,
    override val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    override val importRunId: Id<DbCatalogsBulkProductImportRun>,
    override val importType: ImportType,
    override val documentId: String,
    override val localeKey: LocaleKey,
    override val submittedByUserToken: Token<USER>?,
    override val batchOperationToken: Token<BATCH_OPERATION>,
    override val productCsvByteRange: LongRange,
    override val chunkMetadata: ChunkMetadata,
    override val productCreationSource: ProductCreationSource?,
    override val assignedImages: List<AssignedImage>? = null,
) : ChunkImportJob

// Used for imports which have at most BULK_IMPORT_EXPRESS_QUEUE_THRESHOLD products
internal data class ExpressQueueProductGroupImportJob(
    override val brandToken: Token<BRAND>,
    override val runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    override val importRunId: Id<DbCatalogsBulkProductImportRun>,
    override val importType: ImportType,
    override val documentId: String,
    override val localeKey: LocaleKey,
    override val submittedByUserToken: Token<USER>?,
    override val batchOperationToken: Token<BATCH_OPERATION>,
    override val productCsvByteRange: LongRange,
    override val chunkMetadata: ChunkMetadata,
    override val productCreationSource: ProductCreationSource?,
    override val assignedImages: List<AssignedImage>? = null,
) : ChunkImportJob
