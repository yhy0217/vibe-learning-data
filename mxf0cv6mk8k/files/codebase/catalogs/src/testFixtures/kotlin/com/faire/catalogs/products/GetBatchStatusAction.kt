package com.faire.catalogs.products

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.external.BatchOperationService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.external.api.BatchOperation
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * This is a test-only action to get batch operation status. This is just to make it easier to port tests from backend.
 */
@Singleton
@TagProductArea(ProductArea.TEST)
@OpenForTesting
internal class GetBatchStatusAction @Inject constructor(
    private val batchOperationService: BatchOperationService,
) : WebAction {
    @Get("/test/v1/batch-operations/{token}/status")
    @EndpointPriority(Priority.LOW)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_BATCH_OPERATIONS])
    fun getBatchStatus(
        @PathParam("token") token: String,
    ): BatchOperation {
        return batchOperationService.getStatus(
            operationToken = token.toToken(),
            // placeholder since we don't test the this in catalogs service
            statusUrlGenerator = { "https://www.faire.com".toHttpUrl() },
        )
    }
}
