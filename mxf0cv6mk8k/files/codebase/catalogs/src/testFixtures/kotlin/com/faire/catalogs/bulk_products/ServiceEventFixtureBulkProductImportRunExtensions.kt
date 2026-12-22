@file:TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)

package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkProductImportRun.Mode

private val BULK_PRODUCT_IMPORT_RUN_EVENTS by
    eventIdentifier<Token<BULK_PRODUCT_IMPORT_RUN>, BulkProductImportRunMigratingEvent>()

private const val DEFAULT_DOCUMENT_ID = "document-id"
private const val DEFAULT_UPLOADED_IMAGE_COUNT = 0L
private const val DEFAULT_VERSION = 1L
private val DEFAULT_STATUS = ImportStatus.PENDING
private val DEFAULT_TYPE = ImportType.BULK_UPLOADER
private val DEFAULT_LINESHEET_TYPE = LinesheetConfigType.FAIRE_LINESHEET

private fun buildBulkProductImportRunEvent(
    token: Token<BULK_PRODUCT_IMPORT_RUN>,
    brandToken: Token<BRAND>,
    documentId: String,
    userToken: Token<USER>?,
    batchOperationToken: Token<BATCH_OPERATION>?,
    status: ImportStatus,
    type: ImportType,
    mode: Mode?,
    uploadedImageCount: Long,
    productsToProcessCount: Long?,
    linesheetType: LinesheetConfigType,
    brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
    documentToken: Token<DOCUMENT>?,
    createdAtMillis: Long,
    version: Long,
): BulkProductImportRunMigratingEvent {
    return BulkProductImportRunMigratingEvent(
        version = version,
        token = token,
        brandToken = brandToken,
        documentId = documentId,
        userToken = userToken,
        batchOperationToken = batchOperationToken,
        status = status,
        type = type,
        mode = mode,
        uploadedImageCount = uploadedImageCount,
        productsToProcessCount = productsToProcessCount,
        linesheetType = linesheetType,
        brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
        documentToken = documentToken,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = createdAtMillis,
    )
}

fun ServiceEventFixture.createBulkProductImportRun(
    token: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate(),
    brandToken: Token<BRAND> = Token.generate(),
    documentId: String = DEFAULT_DOCUMENT_ID,
    userToken: Token<USER>? = Token.generate(),
    batchOperationToken: Token<BATCH_OPERATION>? = null,
    status: ImportStatus = DEFAULT_STATUS,
    type: ImportType = DEFAULT_TYPE,
    mode: Mode? = null,
    uploadedImageCount: Long = DEFAULT_UPLOADED_IMAGE_COUNT,
    productsToProcessCount: Long? = null,
    linesheetType: LinesheetConfigType = DEFAULT_LINESHEET_TYPE,
    brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>? = null,
    documentToken: Token<DOCUMENT>? = null,
    createdAtMillis: Long = clock.currentTimeMillis(),
    version: Long = DEFAULT_VERSION,
): BulkProductImportRunMigratingEvent {
    return createEvent(BULK_PRODUCT_IMPORT_RUN_EVENTS, token) {
        buildBulkProductImportRunEvent(
            token = token,
            brandToken = brandToken,
            documentId = documentId,
            userToken = userToken,
            batchOperationToken = batchOperationToken,
            status = status,
            type = type,
            mode = mode,
            uploadedImageCount = uploadedImageCount,
            productsToProcessCount = productsToProcessCount,
            linesheetType = linesheetType,
            brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
            documentToken = documentToken,
            createdAtMillis = createdAtMillis,
            version = version,
        )
    }
}

fun ServiceEventFixture.updateBulkProductImportRun(
    token: Token<BULK_PRODUCT_IMPORT_RUN>,
    eventModifier: (event: BulkProductImportRunMigratingEvent) -> BulkProductImportRunMigratingEvent,
): BulkProductImportRunMigratingEvent = updateEvent(BULK_PRODUCT_IMPORT_RUN_EVENTS, token, eventModifier)

fun ServiceEventFixture.createBulkProductImportRunBatch(
    token: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate(),
    brandToken: Token<BRAND> = Token.generate(),
    eventModifiers: List<(event: BulkProductImportRunMigratingEvent) -> BulkProductImportRunMigratingEvent>,
): List<BulkProductImportRunMigratingEvent> {
    val defaultEvent = buildBulkProductImportRunEvent(
        token = token,
        brandToken = brandToken,
        documentId = DEFAULT_DOCUMENT_ID,
        userToken = Token.generate(),
        batchOperationToken = null,
        status = DEFAULT_STATUS,
        type = DEFAULT_TYPE,
        mode = null,
        uploadedImageCount = DEFAULT_UPLOADED_IMAGE_COUNT,
        productsToProcessCount = null,
        linesheetType = DEFAULT_LINESHEET_TYPE,
        brandCatalogUpdateRequisitionToken = null,
        documentToken = null,
        createdAtMillis = clock.currentTimeMillis(),
        version = DEFAULT_VERSION,
    )

    return createEvents(
        id = BULK_PRODUCT_IMPORT_RUN_EVENTS,
        defaultEvent = defaultEvent,
        keyExtractor = { token },
        eventProviders = eventModifiers,
    )
}
