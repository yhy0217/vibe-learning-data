package com.faire.catalogs.prepack.endpoint

import com.faire.catalogs.prepack.service.PrepackManager
import com.faire.catalogs.prepack.service.PrepackRequestValidator
import com.faire.catalogs.proto.CatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class InternalBulkUpdatePrepacksAction @Inject constructor(
    private val prepackRequestValidator: PrepackRequestValidator,
    private val prepackManager: PrepackManager,
) :
    WebAction, CatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer {

    @BackendAccess
    @LogRequest
    override fun InternalBulkUpdatePrepacks(
        request: InternalBulkUpdatePrepacksRequest,
    ): InternalBulkUpdatePrepacksResponse {
        // This endpoint does not use sessions. This is an internal s2s endpoint that assumes that the caller is a
        // trusted service and has verified ownership.
        prepackRequestValidator.validateInternalBulkUpdatePrepacksRequest(request)

        return InternalBulkUpdatePrepacksResponse(
            prepacks = prepackManager.bulkUpdatePrepacks(request.prepacks),
        )
    }
}
