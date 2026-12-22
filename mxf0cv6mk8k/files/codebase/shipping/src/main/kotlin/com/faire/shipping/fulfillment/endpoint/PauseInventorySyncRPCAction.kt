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
import com.faire.shipping.proto.FulfillmentRPCServiceApisPauseInventorySyncBlockingServer
import com.faire.shipping.proto.PauseInventorySyncRpcRequest
import com.faire.shipping.proto.PauseInventorySyncRpcResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
@OperationalDoc(
    purpose = "Pauses the ShipBob inventory sync for one brand for up to two hours. Called by the monolith " +
        "while it moves a Fulfilled by Faire brand to multi-location inventory, so the sync does not " +
        "write old fulfillment strategies over options the move already changed.",
    failureImpact = "The sync keeps running during the move and can put moved options back on the old " +
        "fulfillment strategy.",
)
internal class PauseInventorySyncRPCAction @Inject constructor(
    private val fulfillmentInventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
) : WebAction, FulfillmentRPCServiceApisPauseInventorySyncBlockingServer {

    @BackendAccess
    @EnableInputValidation
    @DoNotLogRequest
    override fun PauseInventorySync(request: PauseInventorySyncRpcRequest): PauseInventorySyncRpcResponse {
        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken must not be null" }.toToken<BRAND>()
        fulfillmentInventorySyncPauseStore.pause(brandToken)
        return PauseInventorySyncRpcResponse()
    }
}
