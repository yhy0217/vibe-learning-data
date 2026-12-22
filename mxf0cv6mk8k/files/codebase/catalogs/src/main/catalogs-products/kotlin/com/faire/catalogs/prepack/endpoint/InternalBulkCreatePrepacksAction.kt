package com.faire.catalogs.prepack.endpoint

import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.catalogs.prepack.service.PrepackRequestValidator
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class InternalBulkCreatePrepacksAction @Inject constructor(
    private val prepackRequestValidator: PrepackRequestValidator,
    private val prepackManager: PrepackManager,
) : WebAction, CatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer {

    @BackendAccess
    @LogRequest
    override fun InternalBulkCreatePrepacks(
        request: InternalBulkCreatePrepacksRequest,
    ): InternalBulkCreatePrepacksResponse {
        // This endpoint does not use sessions. This is an internal s2s endpoint that assumes that the caller is a
        // trusted service and has verified ownership.
        prepackRequestValidator.validateInternalBulkCreatePrepacksRequest(request)

        return InternalBulkCreatePrepacksResponse(
            prepacks = prepackManager.bulkCreatePrepacks(request.prepacks),
        )
    }
}
