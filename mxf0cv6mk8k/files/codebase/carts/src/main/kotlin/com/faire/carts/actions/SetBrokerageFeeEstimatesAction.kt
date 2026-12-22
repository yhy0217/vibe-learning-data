package com.faire.carts.actions

import com.faire.carts.brokerage.BrokerageFeeEstimatesService
import com.faire.carts.proto.CartsServiceSetBrokerageFeeEstimatesBlockingServer
import com.faire.carts.proto.SetBrokerageFeeEstimatesRequest
import com.faire.carts.proto.SetBrokerageFeeEstimatesResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class SetBrokerageFeeEstimatesAction @Inject constructor(
    private val brokerageFeeEstimatesService: BrokerageFeeEstimatesService,
) : WebAction, CartsServiceSetBrokerageFeeEstimatesBlockingServer {

    /**
     * RPC action to receive brokerage fee estimates from monolith and upsert into carts replica.
     */
    @BackendAccess
    @LogRequest
    override fun SetBrokerageFeeEstimates(request: SetBrokerageFeeEstimatesRequest): SetBrokerageFeeEstimatesResponse {
        brokerageFeeEstimatesService.setBrokerageFeeEstimates(request)
        return SetBrokerageFeeEstimatesResponse()
    }
}
