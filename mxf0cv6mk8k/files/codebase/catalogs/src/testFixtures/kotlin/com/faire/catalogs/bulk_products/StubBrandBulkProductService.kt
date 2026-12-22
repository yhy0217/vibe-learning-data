package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.notImplemented
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkProductImportRunsResults
import com.faire.catalogs.bulk_products.service.PhotoUploadFile
import com.faire.catalogs.bulk_products.service.PhotoUploadFileResult
import com.faire.catalogs.bulk_products.service.ProductExportRequest
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.service.WorkatoImportRunOutcome
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.BatchedProductImportRunRequest
import com.faire.proto.data.BatchedProductImportRunResponse
import com.faire.proto.data.BulkProductClassifyDocumentsResponse
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunDetails
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.io.InputStream
import java.net.URI

@Singleton
internal class StubBrandBulkProductService @Inject constructor() : BrandBulkProductService {
    override fun exportProducts(
        brandToken: Token<TokenType.BRAND>,
        userToken: Token<TokenType.USER>,
        productExport: ProductExportRequest,
        columnFilters: ExportColumnFilters,
        allowAsync: Boolean,
    ): BrandBulkProductService.ProductExportResponse {
        throw notImplemented()
    }

    override fun importProductsFromXlsxAsync(
        brandToken: Token<TokenType.BRAND>,
        userToken: Token<TokenType.USER>,
        inputStream: InputStream,
        importType: BulkProductImportRun.ImportType,
        mode: BulkProductImportRun.Mode,
    ): BulkProductImportRun {
        throw notImplemented()
    }

    override fun createImportRun(
        brandToken: Token<TokenType.BRAND>,
        userToken: Token<TokenType.USER>,
        inputStream: InputStream?,
        importType: BulkProductImportRun.ImportType,
        brandCatalogUpdateRequisitionToken: Token<TokenType.BRAND_CATALOG_UPDATE_REQUISITION>?,
        mode: BulkProductImportRun.Mode,
    ): BulkProductImportRun {
        throw notImplemented()
    }

    override fun updateImportRunDocument(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
        inputStream: InputStream,
    ): BulkProductImportRun {
        throw notImplemented()
    }

    override fun createImportRunsFromDocuments(
        brandToken: Token<TokenType.BRAND>,
        userToken: Token<TokenType.USER>,
        documentTokens: List<Token<TokenType.DOCUMENT>>,
        importType: BulkProductImportRun.ImportType,
        classificationToDocumentTokens: List<BatchedProductImportRunRequest.ClassificationToDocumentTokens>,
        brandCatalogUpdateRequisitionToken: Token<TokenType.BRAND_CATALOG_UPDATE_REQUISITION>?,
    ): List<BatchedProductImportRunResponse.DocumentImportRun> {
        throw notImplemented()
    }

    override fun submitRunForAsyncImport(
        importRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
        brandToken: Token<TokenType.BRAND>,
        mode: BulkProductImportRun.Mode?,
    ) {
        throw notImplemented()
    }

    override fun createBulkImportTemplate(brandToken: Token<TokenType.BRAND>): BrandBulkProductService.XlsxStreamWriter {
        throw notImplemented()
    }

    override fun createValidationOnlyBulkImportTemplate(brandToken: Token<TokenType.BRAND>): BrandBulkProductService.XlsxStreamWriter {
        throw notImplemented()
    }

    override fun findBulkProductImportRunsFor(
        brandToken: Token<TokenType.BRAND>,
        importTypes: List<BulkProductImportRun.ImportType>,
        importStatuses: List<BulkProductImportRun.ImportStatus>,
        userToken: Token<TokenType.USER>?,
        pageNumber: Int?,
        pageSize: Int?,
        includeLiveOutcomeCounts: Boolean,
        includeLiveOutcomePreviewProducts: Boolean,
    ): BulkProductImportRunsResults {
        throw notImplemented()
    }

    override fun getBulkProductImportRunDetails(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
    ): BulkProductImportRunDetails {
        throw notImplemented()
    }

    override fun getGroupedBulkProductImportRunLogs(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
    ): List<GroupedBulkProductImportRunLog> {
        throw notImplemented()
    }

    override fun getBulkProductImportRunEntityLogs(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
    ): List<EntityLevelBulkProductImportRunLog> {
        throw notImplemented()
    }

    override fun getImportRunToken(batchOperationToken: Token<TokenType.BATCH_OPERATION>): Token<TokenType.BULK_PRODUCT_IMPORT_RUN>? {
        throw notImplemented()
    }

    override fun saveImage(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
        inputStream: InputStream,
    ): SaveImageResult {
        throw notImplemented()
    }

    override fun savePhotoUploads(
        brandToken: Token<TokenType.BRAND>,
        documentToken: Token<TokenType.DOCUMENT>,
        files: List<PhotoUploadFile>,
    ): List<PhotoUploadFileResult> {
        throw notImplemented()
    }

    override fun deleteImage(
        brandToken: Token<TokenType.BRAND>,
        bulkProductImportRunToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
        fileName: String,
    ) {
        throw notImplemented()
    }

    override fun getLargeCatalogDownloadUri(
        brandToken: Token<TokenType.BRAND>,
        batchOperationToken: Token<TokenType.BATCH_OPERATION>,
        chunkNumber: Int,
    ): URI? {
        throw notImplemented()
    }

    override fun getLargeCatalogExpiryTime(batchOperationToken: Token<TokenType.BATCH_OPERATION>): DateTime? {
        throw notImplemented()
    }

    override fun buildWeightsAndDimsProductExport(brandToken: Token<TokenType.BRAND>): ProductExportRequest {
        throw notImplemented()
    }

    override fun classifyDocuments(
        brandToken: Token<TokenType.BRAND>,
        documentTokens: List<Token<TokenType.DOCUMENT>>,
    ): BulkProductClassifyDocumentsResponse {
        throw notImplemented()
    }

    override fun getWorkatoImportRunOutcome(
        brandToken: Token<TokenType.BRAND>,
        runToken: Token<TokenType.BULK_PRODUCT_IMPORT_RUN>,
    ): WorkatoImportRunOutcome? {
        return null
    }
}
