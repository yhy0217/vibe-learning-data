package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobSearchTransactionsRequest
import com.faire.vendor.shipbob.models.ShipbobSearchTransactionsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobTransactionsClient @Inject constructor(
    private val shipbobServiceApi: ShipbobServiceApi,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
) {
    fun searchTransactions(request: ShipbobSearchTransactionsRequest): ShipbobSearchTransactionsResponse {
        return searchTransactions(request = request, cursor = null)
    }

    fun searchTransactions(cursor: String): ShipbobSearchTransactionsResponse {
        return searchTransactions(request = ShipbobSearchTransactionsRequest(), cursor = cursor)
    }

    private fun searchTransactions(
        request: ShipbobSearchTransactionsRequest,
        cursor: String?,
    ): ShipbobSearchTransactionsResponse {
        // This endpoint uses a PAT for authorization to call the parent "Faire" account
        return shipbobServiceApi.searchTransactions(
            authorization = shipbobAuthorizationResolver.forParentAccount(),
            request = request,
            cursor = cursor,
        ).safeExecuteOrThrowBasedOnFailure { error(it) }
    }
}
