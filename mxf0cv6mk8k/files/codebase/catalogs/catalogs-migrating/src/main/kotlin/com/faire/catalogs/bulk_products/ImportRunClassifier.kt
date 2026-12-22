package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE

private val PHOTOS_BEFORE_RUN_CLASSIFICATIONS = setOf(SHOPIFY_TEMPLATE, ETSY_TEMPLATE, WOO_COMMERCE_TEMPLATE, N41_TEMPLATE)
private val LEFT_FOR_ANOTHER_MAPPER_DELIVERY_STATUSES = setOf(SUBMITTED, IN_PROGRESS, COMPLETE)

/**
 * Gives both bulk uploaders the same rules for routing photos uploaded before a run exists and for
 * protecting an import from a stale delivery of its mapper job.
 */
object ImportRunClassifier {
    /**
     * Identifies platform documents whose photos must be available to the mapper before it submits the run.
     * The upload modal does not attach photos to platform runs; it attaches photos to returned Faire template runs,
     * including legacy multi-image runs, after creation.
     */
    fun receivesPhotosBeforeRun(classification: BulkUploadDocumentClassification): Boolean =
        classification in PHOTOS_BEFORE_RUN_CLASSIFICATIONS

    /**
     * The photo-uploads folders every platform run of one create request copies from: the request's documents that
     * [receivesPhotosBeforeRun], in request order and capped at [PhotoUploads.MAX_FOLDERS_PER_RUN].
     *
     * Every platform run of the request gets the same folders, because the modal puts all the request's photos in one
     * folder that need not be the run's own document. Faire template documents are left out before the cap, so they can
     * never push the folder that holds the photos, the first platform document's, past it.
     *
     * @param requestDocumentTokens The request's documents, in the order the brand uploaded them.
     * @param classificationMap The documents of each classification create maps with a mapper job.
     */
    fun photoUploadFolders(
        requestDocumentTokens: List<Token<DOCUMENT>>,
        classificationMap: Map<BulkUploadDocumentClassification, Set<Token<DOCUMENT>>>,
    ): List<Token<DOCUMENT>> {
        val photoReceivingDocuments = classificationMap.asSequence()
            .filter { receivesPhotosBeforeRun(it.key) }
            .flatMap { it.value }
            .toSet()
        return requestDocumentTokens.asSequence()
            .filter { it in photoReceivingDocuments }
            .take(PhotoUploads.MAX_FOLDERS_PER_RUN)
            .toList()
    }

    /**
     * Tells a mapper delivery to leave a run alone when another delivery has already moved it past mapping.
     * This also protects completed runs: a stale failure must not overwrite an import's final outcome.
     */
    fun isLeftForAnotherMapperDelivery(status: ImportStatus): Boolean = status in LEFT_FOR_ANOTHER_MAPPER_DELIVERY_STATUSES
}
