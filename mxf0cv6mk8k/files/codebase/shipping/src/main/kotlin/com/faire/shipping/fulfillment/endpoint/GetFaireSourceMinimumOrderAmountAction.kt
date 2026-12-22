package com.faire.shipping.fulfillment.endpoint

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shipping.proto.GetFaireSourceMinimumOrderAmountResponse
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
@OpenForTesting
internal class GetFaireSourceMinimumOrderAmountAction @Inject constructor(
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) : WebAction {

    @EndpointPriority(Priority.NORMAL)
    @Get("/api/v3/shipping/faire-source/minimum-order-amount")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun getFaireSourceMinimumOrderAmount(): GetFaireSourceMinimumOrderAmountResponse {
        return GetFaireSourceMinimumOrderAmountResponse(
            minimumOrderAmount = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(),
        )
    }
}
