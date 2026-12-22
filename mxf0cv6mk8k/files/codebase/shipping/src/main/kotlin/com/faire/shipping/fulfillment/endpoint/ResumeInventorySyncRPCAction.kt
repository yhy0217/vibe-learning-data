package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.proto.FulfillmentRPCServiceApisResumeInventorySyncBlockingServer
import com.faire.shipping.proto.ResumeInventorySyncRpcRequest
import com.faire.shipping.proto.ResumeInventorySyncRpcResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
@OperationalDoc(
    purpose = "Resumes the ShipBob inventory sync for one brand that was paused while the monolith moved it " +
        "to multi-location inventory.",
    failureImpact = "The brand skips inventory sync cycles until the two-hour pause expires.",
)
internal class ResumeInventorySyncRPCAction @Inject constructor(
    private val fulfillmentInventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
) : WebAction, FulfillmentRPCServiceApisResumeInventorySyncBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @DoNotLogRequest
    override fun ResumeInventorySync(request: ResumeInventorySyncRpcRequest): ResumeInventorySyncRpcResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken must not be null" }.toToken<BRAND>()
        fulfillmentInventorySyncPauseStore.resume(brandToken)
        return ResumeInventorySyncRpcResponse()
    }
}
