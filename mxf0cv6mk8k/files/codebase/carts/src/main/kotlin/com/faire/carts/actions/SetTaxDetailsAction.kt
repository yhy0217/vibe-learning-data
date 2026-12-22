package com.faire.carts.actions

import com.faire.carts.proto.CartsServiceSetTaxDetailsBlockingServer
import com.faire.carts.proto.SetTaxDetailsRequest
import com.faire.carts.proto.SetTaxDetailsResponse
import com.faire.carts.taxes.TaxDetailsService
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.DUTIES)
@OpenForTesting
internal class SetTaxDetailsAction @Inject constructor(
    private val taxDetailsService: TaxDetailsService,
) : WebAction, CartsServiceSetTaxDetailsBlockingServer {
    @BackendAccess
    @LogRequest
    override fun SetTaxDetails(request: SetTaxDetailsRequest): SetTaxDetailsResponse {
        taxDetailsService.setTaxDetails(request)

        return SetTaxDetailsResponse()
    }
}
