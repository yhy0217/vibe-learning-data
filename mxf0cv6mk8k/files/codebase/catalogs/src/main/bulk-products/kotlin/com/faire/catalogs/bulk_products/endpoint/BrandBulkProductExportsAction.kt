package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Asynchronous
import com.faire.catalogs.bulk_products.service.BrandBulkProductService.ProductExportResponse.Synchronous
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchSummary
import com.faire.catalogs.bulk_products.service.BulkProductExportBatchesFetcher
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKind
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkStatus
import com.faire.catalogs.bulk_products.service.BulkProductExportContext
import com.faire.catalogs.bulk_products.service.BulkProductExportRequestResolver
import com.faire.catalogs.bulk_products.service.SpecifiedProductsExport
import com.faire.catalogs.products.endpoint.SelectedProductTokensResolver
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BulkProductExportBatch
import com.faire.proto.data.BulkProductExportBatchListResponse
import com.faire.proto.data.BulkProductExportRequest
import com.faire.proto.data.BulkProductExportRequest.ExportType.WEIGHTS_AND_DIMS_COLLECTION
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import misk.web.toResponseBody
import okhttp3.Headers
import java.util.concurrent.TimeUnit

private const val EXPORT_FILE_NAME = "faire-products.xlsx"
private const val LOCATION_HEADER = "Location"
private const val HTTP_MOVED_PERMANENTLY = 301
private const val HTTP_TEMPORARY_REDIRECT = 307

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class BrandBulkProductExportsAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val sessionDataProvider: SessionDataProvider,
    private val clock: Clock,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val bulkProductExportBatchesFetcher: BulkProductExportBatchesFetcher,
    private val gson: Gson,
    private val selectedProductTokensResolver: SelectedProductTokensResolver,
) : WebAction {
    @Post("${BrandBulkProductsPaths.PREFIX}/export")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @Deadline(1, TimeUnit.MINUTES)
    @EndpointPriority(Priority.LOW)
    @LogRequest
    @EnableInputValidation
    fun exportBrandProducts(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody productExportRequest: BulkProductExportRequest,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val userToken = checkNotNull(sessionDataProvider.getOrThrow().userToken)
        val taxonomyTypesForColumnFilters = productExportRequest
            .productTypeSpecificExport
            ?.taxonomyTypeTokens
            ?.mapToSet { it.toToken<TAXONOMY_TYPE>() }
            ?.takeIf { it.isNotEmpty() }
        val columnFilters = ExportColumnFilters(
            taxonomyTypes = taxonomyTypesForColumnFilters,
            brandToken = brandToken,
        )

        val selection = productExportRequest.selection
        val productExport = when {
            selection != null -> SpecifiedProductsExport(
                productTokens = selectedProductTokensResolver.getSelectedProductTokens(brandToken, selection),
            )
            productExportRequest.exportType == WEIGHTS_AND_DIMS_COLLECTION ->
                brandBulkProductService.buildWeightsAndDimsProductExport(brandToken)
            else -> BulkProductExportRequestResolver.resolve(
                exportType = productExportRequest.exportType,
                productTokens = productExportRequest.productTokens.map { it.toToken<PRODUCT>() },
                productFilters = productExportRequest.productFilters,
            )
        }

        return when (val export = brandBulkProductService.exportProducts(brandToken, userToken, productExport, columnFilters)) {
            is Asynchronous -> BulkProductsActionResponses.acceptedExport(gson, export.batchOperationToken)
            is Synchronous -> BulkProductsActionResponses.xlsxDownload(EXPORT_FILE_NAME, export.xlsxStreamWriter)
        }
    }

    @Get("${BrandBulkProductsPaths.PREFIX}/export/{batch_operation_token}/{chunk_number}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    fun downloadLargeExportCatalog(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("batch_operation_token") requestBatchOperationToken: String,
        @PathParam("chunk_number") requestChunkNumber: Int,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        requestGuard.acquireDocumentAccess(brandToken)
        val batchOperationToken = requestBatchOperationToken.toToken<BATCH_OPERATION>()

        val downloadUri = brandBulkProductService.getLargeCatalogDownloadUri(
            brandToken = brandToken,
            batchOperationToken = batchOperationToken,
            chunkNumber = requestChunkNumber,
        ) ?: throw notFound()

        val expiryTime = brandBulkProductService.getLargeCatalogExpiryTime(batchOperationToken)
        if (expiryTime == null || clock.currentDateTime() > expiryTime) {
            val urlBuilder = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false)
            return redirect(HTTP_MOVED_PERMANENTLY, urlBuilder.largeCatalogExpiredRedirectPage(brandToken).toString())
        }
        return redirect(HTTP_TEMPORARY_REDIRECT, downloadUri.toString())
    }

    @Get("${BrandBulkProductsPaths.PREFIX}/export-batches")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
    fun listBulkProductExportBatches(
        @PathParam("brand_token") requestBrandToken: String,
    ): BulkProductExportBatchListResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = false, alwaysIncludeLoginToken = false)
        return BulkProductExportBatchListResponse(
            batches = bulkProductExportBatchesFetcher.fetch(brandToken).map { it.toProto(brandToken, urlFactory) },
        )
    }

    private fun redirect(statusCode: Int, location: String): Response<ResponseBody> {
        return Response(
            body = "".toResponseBody(),
            headers = Headers.headersOf(LOCATION_HEADER, location),
            statusCode = statusCode,
        )
    }

    private fun BulkProductExportBatchSummary.toProto(
        brandToken: Token<BRAND>,
        urlFactory: UrlFactory,
    ): BulkProductExportBatch {
        return BulkProductExportBatch(
            batchOperationToken = batchOperationToken.id,
            status = status.toProto(),
            createdAt = createdAt.millis,
            completedAt = completedAt?.millis,
            expiresAt = expiresAt?.millis,
            requestedByUserToken = requestedByUserToken.id,
            chunks = chunks.map { chunk ->
                BulkProductExportBatch.Chunk(
                    chunkNumber = chunk.chunkNumber,
                    status = chunk.status.toProto(),
                    fileName = chunk.fileName,
                    downloadUrl = urlFactory
                        .catalogsBrandDownloadCatalogChunk(brandToken, batchOperationToken, chunk.chunkNumber)
                        .toString(),
                    firstProductName = chunk.startingKey,
                    lastProductName = chunk.endingKey,
                )
            },
            type = kind.toProto(),
            bulkProductImportRunToken = bulkProductImportRunToken?.id,
            context = context?.toProto(),
        )
    }

    private fun BulkProductExportChunkKind.toProto(): BulkProductExportBatch.Type {
        return when (this) {
            BulkProductExportChunkKind.CATALOG -> BulkProductExportBatch.Type.CATALOG
            BulkProductExportChunkKind.ANNOTATED_FILE -> BulkProductExportBatch.Type.ANNOTATED_FILE
            BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS ->
                BulkProductExportBatch.Type.COLLECTION_BULK_ADD_PRODUCTS
        }
    }

    private fun BulkProductExportBatchStatus.toProto(): BulkProductExportBatch.Status {
        return when (this) {
            BulkProductExportBatchStatus.IN_PROGRESS -> BulkProductExportBatch.Status.IN_PROGRESS
            BulkProductExportBatchStatus.COMPLETED -> BulkProductExportBatch.Status.COMPLETED
            BulkProductExportBatchStatus.FAILED -> BulkProductExportBatch.Status.FAILED
            BulkProductExportBatchStatus.EXPIRED -> BulkProductExportBatch.Status.EXPIRED
        }
    }

    private fun BulkProductExportChunkStatus.toProto(): BulkProductExportBatch.Chunk.Status {
        return when (this) {
            BulkProductExportChunkStatus.PENDING -> BulkProductExportBatch.Chunk.Status.PENDING
            BulkProductExportChunkStatus.SUCCEEDED -> BulkProductExportBatch.Chunk.Status.SUCCEEDED
            BulkProductExportChunkStatus.FAILED -> BulkProductExportBatch.Chunk.Status.FAILED
        }
    }
}

private fun BulkProductExportContext.toProto(): BulkProductExportBatch.Context {
    return BulkProductExportBatch.Context(
        scope = when {
            selectedProductCount != null -> BulkProductExportBatch.Context.Scope.SELECTED
            productFilters != null -> BulkProductExportBatch.Context.Scope.FILTERED
            else -> BulkProductExportBatch.Context.Scope.ALL
        },
        includeUnpublished = includeUnpublished,
        productFilters = productFilters,
        selectedProductCount = selectedProductCount,
        filterTokenLabels = filterTokenLabels,
    )
}
