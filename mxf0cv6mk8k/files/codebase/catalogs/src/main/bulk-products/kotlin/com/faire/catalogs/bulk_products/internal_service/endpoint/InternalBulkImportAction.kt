package com.faire.catalogs.bulk_products.internal_service.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedRequiredToken
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.product_xlsx.internal_service.CreateBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunErrorsResponse
import com.faire.brand.product_xlsx.internal_service.GetBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.ImportBulkImportRunResponse
import com.faire.brand.product_xlsx.internal_service.UpdateBulkImportSheetResponse
import com.faire.brand.product_xlsx.internal_service.ValidateBulkImportRunResponse
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_WORKATO_BULK_IMPORTS_260827
import com.faire.catalogs.bulk_products.endpoint.BulkProductsMultipartParts
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoBulkImportRunMapper
import com.faire.catalogs.bulk_products.internal_service.service.WorkatoImportRunRequisitionValidator
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkImportRunLifecycle
import com.faire.catalogs.bulk_products.service.ImageBatchFailureCodeResolver
import com.faire.catalogs.bulk_products.service.ImageNameNormalizer
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.service.WorkatoImportRunOutcome
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CATALOG_UPDATE_REQUISITION
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceSession
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.Mode
import com.faire.proto.data.BulkProductImportRun.Mode.COMMIT
import com.faire.proto.data.BulkProductImportRun.Mode.DRY_RUN
import com.faire.proto.data.ImageBatchUploadFailureCode
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_MISSING_FILE_NAME
import com.faire.proto.data.ImageBatchUploadResponse
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.users.InternalUserIdentityClient
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.Put
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import java.io.ByteArrayInputStream

private const val MULTIPART_FORM_DATA = "multipart/form-data"
private const val RUNS_PATH = "/api/catalogs/internal/bulk-imports/brands/{brand_token}/runs"
private const val IMAGES_FIELD_NAME = "files"
private const val MAX_IMAGES_PER_BATCH = 10

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class InternalBulkImportAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val internalUserIdentityClient: InternalUserIdentityClient,
    private val workatoImportRunRequisitionValidator: WorkatoImportRunRequisitionValidator,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val settings: Settings,
    private val transactor: Transactor,
) : WebAction {
    @Post(RUNS_PATH)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun createBulkImportRun(
        @PathParam("brand_token") brandTokenString: String,
        @QueryParam("requisition_token") requisitionTokenString: String?,
    ): CreateBulkImportRunResponse {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        requireWorkatoBulkImportsEnabled(brandToken)
        val requisitionToken = requisitionTokenString?.toValidatedRequiredToken<BRAND_CATALOG_UPDATE_REQUISITION>()
        if (requisitionToken != null) {
            workatoImportRunRequisitionValidator.requireLinkable(requisitionToken)
        }

        val importRun = brandBulkProductService.createImportRun(
            brandToken = brandToken,
            userToken = internalUserIdentityClient.robotUserToken,
            inputStream = null,
            importType = BULK_UPLOADER,
            brandCatalogUpdateRequisitionToken = requisitionToken,
            mode = DRY_RUN,
        )

        return CreateBulkImportRunResponse(runToken = importRun.token)
    }

    @Put("$RUNS_PATH/{run_token}/sheet")
    @RequestContentType(MULTIPART_FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun updateBulkImportSheet(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
        @RequestBody multipartReader: MultipartReader,
    ): UpdateBulkImportSheetResponse {
        val (brandToken, runToken) = requireStagedRun(brandTokenString, runTokenString)

        val sheet = BulkProductsMultipartParts.readSpreadsheet(multipartReader)

        val importRun = brandBulkProductService.updateImportRunDocument(
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            inputStream = ByteArrayInputStream(sheet.bytes),
        )

        return UpdateBulkImportSheetResponse(runToken = importRun.token)
    }

    @Post("$RUNS_PATH/{run_token}/images")
    @RequestContentType(MULTIPART_FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun uploadBulkImportImages(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
        @RequestBody multipartReader: MultipartReader,
    ): ImageBatchUploadResponse {
        val (brandToken, runToken) = requireStagedRun(brandTokenString, runTokenString)

        val parts = BulkProductsMultipartParts.read(multipartReader, IMAGES_FIELD_NAME, MAX_IMAGES_PER_BATCH)
        if (parts.isEmpty()) {
            throw badRequest(MISSING_IMAGE_FILES_MESSAGE)
        }
        if (parts.size > MAX_IMAGES_PER_BATCH) {
            throw badRequest("Exceeded max images per batch. Please limit to $MAX_IMAGES_PER_BATCH files per request")
        }

        val fileNameFailureMessages = mutableMapOf<String, String>()
        val fileNameFailureCodes = mutableMapOf<String, ImageBatchUploadFailureCode>()
        val fileNameSuccesses = mutableMapOf<String, Boolean>()
        val savedNormalizedKeys = brandBulkProductImageFileStore.getImageKeys(brandToken, runToken).toMutableSet()
        var missingFileNameCount = 0
        for (part in parts) {
            val fileName = part.fileName
            if (fileName.isNullOrBlank()) {
                missingFileNameCount += 1
                val missingFileKey = "missing-file-name-$missingFileNameCount"
                fileNameSuccesses[missingFileKey] = false
                fileNameFailureMessages[missingFileKey] = MISSING_IMAGE_FILE_NAME_MESSAGE
                fileNameFailureCodes[missingFileKey] = IMAGE_BATCH_UPLOAD_FAILURE_CODE_MISSING_FILE_NAME
                continue
            }
            val normalizedFileName = ImageNameNormalizer.normalize(fileName)
            if (normalizedFileName in savedNormalizedKeys) {
                fileNameSuccesses[fileName] = false
                fileNameFailureMessages[fileName] = DUPLICATE_IMAGE_FILE_NAME_MESSAGE
                fileNameFailureCodes[fileName] = IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME
                continue
            }

            val imageInputStream = ByteArrayInputStream(part.bytes)
            when (val result = brandBulkProductService.saveImage(brandToken, runToken, fileName, imageInputStream)) {
                is SaveImageResult.Success -> {
                    savedNormalizedKeys.add(normalizedFileName)
                    fileNameSuccesses[fileName] = true
                }

                is SaveImageResult.Error -> {
                    fileNameSuccesses[fileName] = false
                    fileNameFailureMessages[fileName] = result.error.englishMessage
                    fileNameFailureCodes[fileName] = ImageBatchFailureCodeResolver.resolve(result.reason)
                }
            }
        }

        return ImageBatchUploadResponse(
            fileNameUploadSuccess = fileNameSuccesses,
            fileNameFailureMessages = fileNameFailureMessages,
            fileNameFailureCodes = fileNameFailureCodes,
        )
    }

    @Post("$RUNS_PATH/{run_token}/validate")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun validateBulkImportRun(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
    ): ValidateBulkImportRunResponse {
        val runToken = submitStagedRun(brandTokenString, runTokenString, DRY_RUN)
        return ValidateBulkImportRunResponse(runToken = runToken.id)
    }

    @Post("$RUNS_PATH/{run_token}/import")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun importBulkImportRun(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
    ): ImportBulkImportRunResponse {
        val runToken = submitStagedRun(brandTokenString, runTokenString, COMMIT)
        return ImportBulkImportRunResponse(runToken = runToken.id)
    }

    @Get("$RUNS_PATH/{run_token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    fun getBulkImportRun(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
    ): GetBulkImportRunResponse {
        val (brandToken, runToken) = requireEnabledTokens(brandTokenString, runTokenString)
        val outcome = findWorkatoRunOutcome(brandToken, runToken)
        val details = brandBulkProductService.getBulkProductImportRunDetails(brandToken, runToken)
        return WorkatoBulkImportRunMapper.toStatusResponse(
            details = details,
            hasPersistedOverview = outcome.hasPersistedOverview,
            importLanguage = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken).language,
        )
    }

    @Get("$RUNS_PATH/{run_token}/errors")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.WORKATO])
    @EndpointPriority(Priority.LOW)
    fun getBulkImportRunErrors(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("run_token") runTokenString: String,
    ): GetBulkImportRunErrorsResponse {
        val (brandToken, runToken) = requireEnabledTokens(brandTokenString, runTokenString)
        val outcome = findWorkatoRunOutcome(brandToken, runToken)
        if (!WorkatoBulkImportRunMapper.isPassComplete(outcome.importStatus, outcome.hasPersistedOverview)) {
            throw badRequest(IMPORT_RUN_RESULTS_NOT_READY_MESSAGE)
        }
        val details = brandBulkProductService.getBulkProductImportRunDetails(brandToken, runToken)
        val groupedLogs = brandBulkProductService.getGroupedBulkProductImportRunLogs(brandToken, runToken)
        return WorkatoBulkImportRunMapper.toErrorsResponse(
            runLevelLogs = details.runLogs,
            groupedLogs = groupedLogs,
        )
    }

    private fun submitStagedRun(
        brandTokenString: String,
        runTokenString: String,
        mode: Mode,
    ): Token<BULK_PRODUCT_IMPORT_RUN> {
        val (brandToken, runToken) = requireStagedRun(brandTokenString, runTokenString)
        brandBulkProductService.submitRunForAsyncImport(
            importRunToken = runToken,
            brandToken = brandToken,
            mode = mode,
        )
        return runToken
    }

    private fun requireEnabledTokens(
        brandTokenString: String,
        runTokenString: String,
    ): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        val runToken = runTokenString.toValidatedRequiredToken<BULK_PRODUCT_IMPORT_RUN>()
        requireWorkatoBulkImportsEnabled(brandToken)
        return brandToken to runToken
    }

    private fun requireWorkatoBulkImportsEnabled(brandToken: Token<BRAND>) {
        if (!settings.get(brandToken, ENABLE_WORKATO_BULK_IMPORTS_260827)) throw notFound()
    }

    private fun requireStagedRun(
        brandTokenString: String,
        runTokenString: String,
    ): Pair<Token<BRAND>, Token<BULK_PRODUCT_IMPORT_RUN>> {
        val (brandToken, runToken) = requireEnabledTokens(brandTokenString, runTokenString)
        val outcome = findWorkatoRunOutcome(brandToken, runToken, NOT_A_STAGED_WORKATO_RUN_MESSAGE)
        val isWorkatoStagedRun = BulkImportRunLifecycle.isRevalidatableBulkUploaderDryRun(
            importType = BULK_UPLOADER,
            resolvedMode = outcome.resolvedMode,
        ) && outcome.importStatus == PENDING
        if (!isWorkatoStagedRun) {
            throw badRequest(NOT_A_STAGED_WORKATO_RUN_MESSAGE)
        }
        return brandToken to runToken
    }

    private fun findWorkatoRunOutcome(
        brandToken: Token<BRAND>,
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        notAWorkatoRunMessage: String = NOT_A_WORKATO_RUN_MESSAGE,
    ): WorkatoImportRunOutcome {
        return brandBulkProductService.getWorkatoImportRunOutcome(brandToken, runToken) ?: run {
            transactor.callPrimaryReadOnly { session ->
                CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(session, runToken, brandToken)
            }
            throw badRequest(notAWorkatoRunMessage)
        }
    }

    companion object {
        internal const val NOT_A_STAGED_WORKATO_RUN_MESSAGE = "Import run is not a staged Workato bulk import run"
        internal const val NOT_A_WORKATO_RUN_MESSAGE = "Import run was not created by Workato"
        internal const val DUPLICATE_IMAGE_FILE_NAME_MESSAGE = "Duplicate image file name"
        internal const val MISSING_IMAGE_FILE_NAME_MESSAGE = "Image file name is required"
        internal const val MISSING_IMAGE_FILES_MESSAGE = "At least one image file is required"
        internal const val IMPORT_RUN_RESULTS_NOT_READY_MESSAGE =
            "Import run results are not available until the current pass is complete"
    }
}
