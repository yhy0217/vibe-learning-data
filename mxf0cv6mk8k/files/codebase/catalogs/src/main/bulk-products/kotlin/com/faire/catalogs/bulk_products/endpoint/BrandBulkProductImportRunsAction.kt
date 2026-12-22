package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.common.toValidatedRequiredToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExport
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedFileExportScheduler
import com.faire.catalogs.bulk_products.annotated_workbook.service.AnnotatedWorkbookExporter
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkProductExportChunkKindResolver.ANNOTATED_FILE_NAME
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecute
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BulkImportProductsResponse
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRunAnnotatedFileRequest
import com.faire.proto.data.BulkProductImportRunDetailsResponse
import com.faire.proto.data.BulkProductImportRunListResponse
import com.faire.proto.data.BulkProductImportRunLogsResponse
import com.faire.proto.data.PaginationData
import com.faire.proto.data.UserMilestone.BrandMilestone.PRODUCT_CSV_UPLOAD
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetBrandMilestoneRequest
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.Deadline
import com.faire.webserver.ExtraMediaTypes
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.Put
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.Response
import misk.web.ResponseBody
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

private const val MAX_PAGE_SIZE = 100

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class BrandBulkProductImportRunsAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val annotatedWorkbookExporter: AnnotatedWorkbookExporter,
    private val annotatedFileExportScheduler: AnnotatedFileExportScheduler,
    private val internalMilestoneServiceApi: InternalMilestoneServiceApi,
    private val gson: Gson,
) : WebAction {
    @Post("${BrandBulkProductsPaths.PREFIX}/import-runs")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun createBulkProductImportRun(
        @PathParam("brand_token") requestBrandToken: String,
        @QueryParam("brand_catalog_update_requisition_token")
        brandCatalogUpdateRequisitionToken: Token<BRAND_CATALOG_UPDATE_REQUISITION>?,
        @QueryParam("mode") mode: BulkProductImportRun.Mode?,
        @RequestBody multipartReader: MultipartReader,
    ): BulkImportProductsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val userToken = requestGuard.requireSessionUserToken("No user in session")
        val spreadsheet = BulkProductsMultipartParts.readSpreadsheet(multipartReader)
        requestGuard.requireRequisitionAllowed(brandCatalogUpdateRequisitionToken != null)
        requestGuard.requireKnownImportMode(mode)

        val importRun = brandBulkProductService.createImportRun(
            brandToken = brandToken,
            userToken = userToken,
            inputStream = ByteArrayInputStream(spreadsheet.bytes),
            importType = BULK_UPLOADER,
            brandCatalogUpdateRequisitionToken = brandCatalogUpdateRequisitionToken,
            mode = mode ?: BulkProductImportRun.Mode.COMMIT,
        )
        return BulkImportProductsResponse(run = importRun)
    }

    @Put("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun updateBulkProductImportRun(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunTokenString: String,
        @RequestBody multipartReader: MultipartReader,
    ): BulkImportProductsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val spreadsheet = BulkProductsMultipartParts.readSpreadsheet(multipartReader)
        val bulkProductImportRunToken = bulkProductImportRunTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()
        val importRun = brandBulkProductService.updateImportRunDocument(
            brandToken = brandToken,
            bulkProductImportRunToken = bulkProductImportRunToken,
            inputStream = ByteArrayInputStream(spreadsheet.bytes),
        )
        return BulkImportProductsResponse(run = importRun)
    }

    @Get("${BrandBulkProductsPaths.PREFIX}/import-runs")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    fun listBulkProductImportRuns(
        @PathParam("brand_token") requestBrandToken: String,
        @QueryParam("import_type") importType: List<@JvmSuppressWildcards BulkProductImportRun.ImportType>?,
        @QueryParam("import_statuses")
        importStatuses: List<@JvmSuppressWildcards BulkProductImportRun.ImportStatus>?,
        @QueryParam("include_live_outcome_counts") includeLiveOutcomeCounts: Boolean?,
        @QueryParam("include_live_outcome_preview_products") includeLiveOutcomePreviewProducts: Boolean?,
        @QueryParam("page") pageParam: Int?,
        @QueryParam("pageSize") pageSizeParam: Int?,
    ): BulkProductImportRunListResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val page = pageParam ?: 1
        val pageSize = (pageSizeParam ?: MAX_PAGE_SIZE).coerceIn(1, MAX_PAGE_SIZE)

        val results = brandBulkProductService.findBulkProductImportRunsFor(
            brandToken = brandToken,
            importTypes = importType.orEmpty().ifEmpty { listOf(BULK_UPLOADER) },
            importStatuses = importStatuses.orEmpty(),
            pageSize = pageSize,
            pageNumber = page,
            userToken = null,
            includeLiveOutcomeCounts = includeLiveOutcomeCounts == true,
            includeLiveOutcomePreviewProducts = includeLiveOutcomePreviewProducts == true,
        )

        val totalCount = results.totalCount
        return BulkProductImportRunListResponse(
            runs = results.runsAndOverviewsByToken.values.map { it.first }.sortedByDescending { it.createdAt },
            overviews = results.runsAndOverviewsByToken.entries.associate { it.key.id to it.value.second },
            paginationData = PaginationData(
                pageNumber = page.toLong(),
                pageSize = pageSize.toLong(),
                pageCount = (totalCount + pageSize - 1) / pageSize,
                totalResults = totalCount,
            ),
        )
    }

    @Get("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    fun getBulkProductImportRunDetails(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunTokenString: String,
    ): BulkProductImportRunDetailsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val bulkProductImportRunToken = bulkProductImportRunTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()
        val runDetails = brandBulkProductService.getBulkProductImportRunDetails(brandToken, bulkProductImportRunToken)
        return BulkProductImportRunDetailsResponse(
            runDetails = runDetails.copy(
                annotatedFileAvailable = annotatedWorkbookExporter.isAvailable(brandToken, runDetails.run),
            ),
        )
    }

    @Post("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}/logs")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun getBulkProductImportRunLogs(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunTokenString: String,
        @QueryParam("group_entity_logs") groupEntityLogs: Boolean?,
    ): BulkProductImportRunLogsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val bulkProductImportRunToken = bulkProductImportRunTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()

        if (groupEntityLogs == true) {
            return BulkProductImportRunLogsResponse(
                entityLogs = listOf(),
                groupedEntityLogs = brandBulkProductService.getGroupedBulkProductImportRunLogs(
                    brandToken,
                    bulkProductImportRunToken,
                ),
            )
        }
        return BulkProductImportRunLogsResponse(
            entityLogs = brandBulkProductService.getBulkProductImportRunEntityLogs(
                brandToken,
                bulkProductImportRunToken,
            ),
            groupedEntityLogs = listOf(),
        )
    }

    @Post("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}/annotated-file")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(ExtraMediaTypes.APPLICATION_SPREADSHEET)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.VIEW_BULK_PRODUCT_IMPORT_RUNS])
    @Deadline(1, TimeUnit.MINUTES)
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    @EnableInputValidation
    fun downloadAnnotatedFile(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunTokenString: String,
        @RequestBody request: BulkProductImportRunAnnotatedFileRequest,
    ): Response<ResponseBody> {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        val bulkProductImportRunToken = bulkProductImportRunTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()
        requestGuard.acquireDocumentAccess(brandToken)

        return when (val export = annotatedWorkbookExporter.export(brandToken, bulkProductImportRunToken, request)) {
            is AnnotatedFileExport.Generated -> BulkProductsActionResponses.fileDownload(ANNOTATED_FILE_NAME, export.bytes)
            AnnotatedFileExport.TooLarge -> BulkProductsActionResponses.acceptedExport(
                gson = gson,
                batchOperationToken = annotatedFileExportScheduler.schedule(
                    brandToken = brandToken,
                    userToken = checkNotNull(requestGuard.sessionUserTokenOrNull()),
                    runToken = bulkProductImportRunToken,
                    request = request,
                ),
            )
        }
    }

    @Post("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}/submit")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun submitBulkImportRun(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunTokenString: String,
        @QueryParam("mode") mode: BulkProductImportRun.Mode?,
    ): BulkProductImportRunDetailsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        requestGuard.requireSessionUserToken()
        val bulkProductImportRunToken = bulkProductImportRunTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()
        requestGuard.requireKnownImportMode(mode)
        brandBulkProductService.submitRunForAsyncImport(bulkProductImportRunToken, brandToken, mode)

        val milestoneResult = internalMilestoneServiceApi.setBrandMilestones(
            SetBrandMilestoneRequest(
                brandMilestones = listOf(
                    SetBrandMilestoneRequest.BrandMilestonePair(
                        brandToken = brandToken.id,
                        brandMilestone = PRODUCT_CSV_UPLOAD,
                    ),
                ),
            ),
        ).safeExecute()
        if (!milestoneResult.isSuccess()) {
            logger.warn(
                "Failed to record brand milestone after submitting bulk import run",
                CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "bulkProductImportRunToken" to bulkProductImportRunToken.id,
                    "brandMilestone" to PRODUCT_CSV_UPLOAD.name,
                ),
            )
        }

        return BulkProductImportRunDetailsResponse(
            runDetails = brandBulkProductService.getBulkProductImportRunDetails(brandToken, bulkProductImportRunToken),
        )
    }
}
