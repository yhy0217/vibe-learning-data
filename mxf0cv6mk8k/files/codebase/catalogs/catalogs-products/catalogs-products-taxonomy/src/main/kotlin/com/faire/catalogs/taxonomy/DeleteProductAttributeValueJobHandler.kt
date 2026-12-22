package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.ProductTaxonomyAttributeQueries
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class DeleteProductAttributeValueJob(
    /**
     * If [taxonomyTypeToken] is null, then [taxonomyAttributeValueToken] will be
     * deleted for ALL taxonomy types.
     */
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null,
    val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>? = null,
    /** Keyset cursor: last row *scanned* (not matched) in the previous run. */
    val lastId: Id<DbCatalogProductTaxonomyAttributeValue>? = null,
) : MqJob

private const val DELETE_PRODUCT_ATTRIBUTE_VALUE_JOB_SCAN_SIZE = 5_000
private const val DELETE_PRODUCT_ATTRIBUTE_VALUE_JOB_CHUNK_SIZE = 1_000

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class DeleteProductAttributeValueJobHandler internal constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val scanSize: Int,
    private val chunkSize: Int,
) : JobHandler<DeleteProductAttributeValueJob> {
    @Inject
    internal constructor(
        jobPublisher: JobPublisher,
        transactor: Transactor,
        taxonomyLoader: BaseTaxonomyLoader,
    ) : this(
        jobPublisher,
        transactor,
        taxonomyLoader,
        DELETE_PRODUCT_ATTRIBUTE_VALUE_JOB_SCAN_SIZE,
        DELETE_PRODUCT_ATTRIBUTE_VALUE_JOB_CHUNK_SIZE,
    )

    override fun handle(job: DeleteProductAttributeValueJob): JobRun {
        if (job.taxonomyAttributeValueToken == null && job.taxonomyAttributeToken == null) {
            return JobRun.skip()
        }

        val scanResult = transactor.callPrimaryReadOnly { session ->
            val scannedRows = ProductTaxonomyAttributeQueries.findIdsAndProductTokensByAttributeFiltersPaginated(
                session = session,
                taxonomyAttributeValueToken = job.taxonomyAttributeValueToken,
                taxonomyAttributeToken = job.taxonomyAttributeToken,
                lastIdFromPreviousPage = job.lastId,
                scanSize = scanSize,
            )

            val idsToDelete = if (job.taxonomyTypeToken == null) {
                scannedRows.map { it.id }
            } else {
                val matchingProductTokens = ProductQueries.filterTokensByTaxonomyType(
                    session = session,
                    productTokens = scannedRows.mapTo(mutableSetOf()) { it.productToken },
                    taxonomyTypeToken = job.taxonomyTypeToken,
                )
                scannedRows.filter { it.productToken in matchingProductTokens }.map { it.id }
            }

            ScanResult(
                idsToDelete = idsToDelete,
                scannedCount = scannedRows.size,
                lastScannedId = scannedRows.lastOrNull()?.id,
            )
        }

        scanResult.idsToDelete.chunked(chunkSize).forEach { idsChunk ->
            jobPublisher.publish(DeleteProductAttributeValueByIdsChunkJob(idsChunk))
        }

        if (scanResult.scannedCount == scanSize) {
            jobPublisher.publish(job.copy(lastId = scanResult.lastScannedId))
            return JobRun.done()
        }

        taxonomyLoader.invalidateAttributeCaches()
        return JobRun.done()
    }

    private data class ScanResult(
        val idsToDelete: List<Id<DbCatalogProductTaxonomyAttributeValue>>,
        val scannedCount: Int,
        val lastScannedId: Id<DbCatalogProductTaxonomyAttributeValue>?,
    )
}
