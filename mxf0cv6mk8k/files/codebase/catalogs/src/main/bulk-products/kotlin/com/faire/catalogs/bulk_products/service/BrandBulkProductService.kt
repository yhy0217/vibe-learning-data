package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkProductImportRunsResults
import com.faire.catalogs.bulk_products.service.PhotoUploadFile
import com.faire.catalogs.bulk_products.service.PhotoUploadFileResult
import com.faire.catalogs.bulk_products.service.ProductExportRequest
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.service.WorkatoImportRunOutcome
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.USER
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BatchedProductImportRunResponse.DocumentImportRun
import com.faire.proto.data.BulkProductClassifyDocumentsResponse
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.xlsx.columns.filters.ExportColumnFilters
import org.joda.time.DateTime
import java.io.InputStream
import java.io.OutputStream
import java.net.URI

interface BrandBulkProductService {
    /**
     * For bulk product editing.
     * Returns a function which will write a .xlsx export of the brands products to an OutputStream.
     */
    fun exportProducts(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        productExport: ProductExportRequest,
        columnFilters: ExportColumnFilters,
        allowAsync: Boolean = true,
    ): ProductExportResponse

    fun importProductsFromXlsxAsync(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        inputStream: InputStream,
        importType: BulkProductImportRun.ImportType,
        mode: BulkProductImportRun.Mode = BulkProductImportRun.Mode.COMMIT,
    ): BulkProductImportRun

    fun createImportRun(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        inputStream: InputStream?,
        importType: BulkProductImportRun.ImportType,
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        mode: BulkProductImportRun.Mode = BulkProductImportRun.Mode.COMMIT,
    ): BulkProductImportRun

    fun updateImportRunDocument(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        inputStream: InputStream,
    ): BulkProductImportRun

    fun createImportRunsFromDocuments(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        documentTokens: List<Token<DOCUMENT>>,
        importType: BulkProductImportRun.ImportType,
        classificationToDocumentTokens: List<ClassificationToDocumentTokens> = listOf(),
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
    ): List<DocumentImportRun>

    fun submitRunForAsyncImport(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<BRAND>,
        mode: BulkProductImportRun.Mode? = null,
    )

    fun createBulkImportTemplate(brandToken: Token<BRAND>): XlsxStreamWriter

    fun createValidationOnlyBulkImportTemplate(brandToken: Token<BRAND>): XlsxStreamWriter

    fun findBulkProductImportRunsFor(
        brandToken: Token<BRAND>,
        importTypes: List<BulkProductImportRun.ImportType>,
        importStatuses: List<BulkProductImportRun.ImportStatus>,
        userToken: Token<USER>?,
        pageNumber: Int? = null,
        pageSize: Int? = null,
        includeLiveOutcomeCounts: Boolean = false,
        includeLiveOutcomePreviewProducts: Boolean = false,
    ): BulkProductImportRunsResults

    fun getBulkProductImportRunDetails(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): BulkProductImportRunDetails

    fun getGroupedBulkProductImportRunLogs(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<GroupedBulkProductImportRunLog>

    fun getBulkProductImportRunEntityLogs(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): List<EntityLevelBulkProductImportRunLog>

    fun getImportRunToken(
        batchOperationToken: Token<BATCH_OPERATION>,
    ): Token<BULK_PRODUCT_IMPORT_RUN>?

  /*
    * Save the specified file to the brand's image store. Images are grouped by the [bulkProductImportRunToken], and
    * the key is modified from the original in the following way:
    * - lowercase() is called on the file name
    * - any space characters are replaced with underscores
    *
    * By normalizing the file name here, and when looking at the spreadsheet we can eliminate certain errors which
    * are easy for Brands to make while putting together their bulk product import sheets
    */
    fun saveImage(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
        inputStream: InputStream,
    ): SaveImageResult

    /**
     * Stores photos uploaded with a platform file in the folder of [documentToken] before any import run exists, so
     * the runs mapped from that file can use them. Each file gets its own result, in the order given, so the caller can
     * answer per file the way it does for [saveImage]. A disabled setting, an unknown document, or a failed document
     * lookup or folder listing fails the whole request before any photo is written.
     */
    fun savePhotoUploads(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        files: List<PhotoUploadFile>,
    ): List<PhotoUploadFileResult>

    // remove a specified image
    fun deleteImage(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
    )

    fun getLargeCatalogDownloadUri(
        brandToken: Token<BRAND>,
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkNumber: Int,
    ): URI?

    fun getLargeCatalogExpiryTime(batchOperationToken: Token<BATCH_OPERATION>): DateTime?

    fun buildWeightsAndDimsProductExport(brandToken: Token<BRAND>): ProductExportRequest

    fun classifyDocuments(
        brandToken: Token<BRAND>,
        documentTokens: List<Token<DOCUMENT>>,
    ): BulkProductClassifyDocumentsResponse

    fun getWorkatoImportRunOutcome(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): WorkatoImportRunOutcome?

    fun interface XlsxStreamWriter {
        fun write(outputStream: OutputStream)
    }

    sealed interface ProductExportResponse {
        class Synchronous(val xlsxStreamWriter: XlsxStreamWriter) : ProductExportResponse
        class Asynchronous(val batchOperationToken: Token<BATCH_OPERATION>) : ProductExportResponse
    }

    companion object {
        const val IMPORT_RUN_DISPLAY_DURATION_IN_DAYS = 30
    }
}
