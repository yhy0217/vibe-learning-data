package com.faire.carts.actions

import com.faire.carts.proto.CartsServiceSetBrokerageFeeForBrandCartBlockingServer
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.SetBrokerageFeeForBrandCartResponse
import com.faire.carts.taxes.TaxDetailsService
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * RPC action to set brokerage fee estimates for a brand cart using the tax details table.
 * Clears any existing brokerage fee type tax details (ESTIMATED_BROKERAGE_FEES, GUARANTEED_FEES)
 * for the brand cart and replaces them with the provided tax details.
 */
@Singleton
@TagProductArea(ProductArea.DUTIES)
@OpenForTesting
internal class SetBrokerageFeeForBrandCartAction @Inject constructor(
    private val taxDetailsService: TaxDetailsService,
) : WebAction, CartsServiceSetBrokerageFeeForBrandCartBlockingServer {

    @BackendAccess
    @LogRequest
    override fun SetBrokerageFeeForBrandCart(
        request: SetBrokerageFeeForBrandCartRequest,
    ): SetBrokerageFeeForBrandCartResponse {
        taxDetailsService.setBrokerageFeeForBrandCart(request)
        return SetBrokerageFeeForBrandCartResponse(
            isSuccess = true,
        )
    }
}
