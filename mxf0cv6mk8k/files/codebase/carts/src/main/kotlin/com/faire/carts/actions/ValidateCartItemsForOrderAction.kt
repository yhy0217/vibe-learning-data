package com.faire.carts.actions

import com.faire.carts.OrderCartValidator
import com.faire.carts.ValidateCartItemsForOrderService
import com.faire.carts.proto.CartsServiceValidateCartItemsForOrderBlockingServer
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.carts.proto.ValidateCartItemsForOrderResponse
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
@OpenForTesting
internal class ValidateCartItemsForOrderAction @Inject constructor(
    private val orderCartValidators: MutableSet<OrderCartValidator>,
    private val validateCartItemsForOrderService: ValidateCartItemsForOrderService,
) : WebAction, CartsServiceValidateCartItemsForOrderBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @LogRequest
    override fun ValidateCartItemsForOrder(request: ValidateCartItemsForOrderRequest): ValidateCartItemsForOrderResponse {
        val validationParams = validateCartItemsForOrderService.loadValidationParams(request)
        val validationResult = orderCartValidators.firstNotNullOfOrNull { it.validateCartItemsForOrder(validationParams) }

        return ValidateCartItemsForOrderResponse(
            failureReason = validationResult?.failureReason,
            failedBrandTokens = validationResult?.failedBrandTokens?.map { it.id } ?: listOf(),
            failureMessageKey = validationResult?.failureMessageKey,
        )
    }
}
