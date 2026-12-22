package com.faire.carts.v2

import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.api.TooManyRequestsException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.InternalOrderCalculatorServiceApi
import com.faire.proto.data.ProtoOrderBody
import com.faire.proto.data.ProtoOrderResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
internal class OrderCalculatorRpcClient @Inject constructor(
    private val internalOrderCalculatorServiceApi: InternalOrderCalculatorServiceApi,
) {
    fun calculate(request: ProtoOrderBody): ProtoOrderResult {
        val response = internalOrderCalculatorServiceApi.calculateOrder(request).execute()
        if (response.code() == TooManyRequestsException.STATUS_CODE) {
            response.errorBody()?.close()
            throw tooManyRequests("Order-calculator RPC was rate limited")
        }
        check(response.isSuccessful) {
            "Order-calculator RPC call failed with code ${response.code()}: ${response.errorBody()?.string()}"
        }
        return requireNotNull(response.body()) { "Order-calculator RPC returned an empty body" }
    }
}
