package com.faire.catalogs.bulk_products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BatchedProductImportRunRequest
import com.faire.proto.data.BatchedProductImportRunResponse
import com.faire.proto.data.BulkProductClassifyDocumentsRequest
import com.faire.proto.data.BulkProductClassifyDocumentsResponse
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class BrandBulkProductDocumentsAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val requestGuard: BrandBulkProductsRequestGuard,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) : WebAction {
    @Post("${BrandBulkProductsPaths.PREFIX}/batch-import-runs")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun createBatchedProductImportRun(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody request: BatchedProductImportRunRequest,
    ): BatchedProductImportRunResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        requestGuard.acquireDocumentAccess(brandToken)
        val userToken = requestGuard.requireSessionUserToken("No user in session")
        requestGuard.requireRequisitionAllowed(request.brandCatalogUpdateRequisitionToken != null)

        val importRuns = brandBulkProductService.createImportRunsFromDocuments(
            brandToken = brandToken,
            userToken = userToken,
            documentTokens = request.documentTokens.map { it.toToken() },
            importType = BULK_UPLOADER,
            classificationToDocumentTokens = request.classificationToDocumentTokens,
            brandCatalogUpdateRequisitionToken = request.brandCatalogUpdateRequisitionToken?.toToken(),
        )
        return BatchedProductImportRunResponse(documentImportRuns = importRuns)
    }

    @Post("${BrandBulkProductsPaths.PREFIX}/classify-documents")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun classifyDocuments(
        @PathParam("brand_token") requestBrandToken: String,
        @RequestBody request: BulkProductClassifyDocumentsRequest,
    ): BulkProductClassifyDocumentsResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        requestGuard.acquireDocumentAccess(brandToken)
        val response = brandBulkProductService.classifyDocuments(
            brandToken = brandToken,
            documentTokens = request.documentTokens.map { it.toToken() },
        )
        if (request.documentTokens.isNotEmpty()) {
            llmBulkUploadAndActionsExperiment.recordAssignment(brandToken)
        }
        return response
    }
}
