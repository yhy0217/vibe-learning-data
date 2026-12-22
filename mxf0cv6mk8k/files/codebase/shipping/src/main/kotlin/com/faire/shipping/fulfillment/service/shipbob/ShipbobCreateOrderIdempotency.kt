package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.vendor.shipbob.ShipbobServiceApi

internal object ShipbobCreateOrderIdempotency {
    fun isExistingOrderReferenceIdError(
        result: RetrofitResult<*, String>,
    ): Boolean {
        return ShipbobRetrofitErrors.isExistingOrderReferenceIdError(result)
    }

    fun fetchExistingOrderIdByReferenceId(
        shipbobServiceApi: ShipbobServiceApi,
        authorization: String,
        channelId: String,
        referenceId: String,
    ): Long {
        val orders = shipbobServiceApi.listOrders(
            authorization = authorization,
            channelId = channelId,
            referenceIds = referenceId,
        ).safeExecuteOrThrowBasedOnFailure { error(it) }

        val matchingOrder = orders.singleOrNull { it.referenceId == referenceId }
        requireNotNull(matchingOrder) {
            "ShipBob createOrder reported existing ReferenceId=$referenceId but listOrders returned no match"
        }
        return matchingOrder.id
    }
}
