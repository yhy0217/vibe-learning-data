package com.faire.carts.producers

import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric
import com.faire.carts.v2.CartUpdateCoalescingLock
import com.faire.carts.v2.CartsUpdateCartRequestProcessor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartUpdateWriteProducer @Inject constructor(
    private val cartUpdateCoalescingLock: CartUpdateCoalescingLock,
    private val updateCartRequestProcessor: CartsUpdateCartRequestProcessor,
) : Producer {
    @Produces
    fun produces(
        request: CartUpdateRequest,
        currencyUnit: CurrencyUnit,
        preloadedInputs: CartUpdatePreloadedInputs,
    ): UpdateCartResultAndLoggingData {
        return cartUpdateCoalescingLock.withLock(request.cartToken) {
            updateCartRequestProcessor.processUpdateCartRequest(
                cartToken = request.cartToken,
                cartItemsForUpdate = request.cartItemsForUpdate,
                brandCartsForUpdate = request.brandCartsForUpdate,
                requestedShipDates = request.requestedShipDates,
                currencyUnit = currencyUnit,
                isForBrandInvoice = request.isForBrandInvoice,
                transactionReadsPath = CartUpdateWriteTransactionReadsMetric.Path.PRODUCER_GRAPH,
                preloadedInputs = preloadedInputs,
                refreshIssuesAfterCommit = true,
            )
        }
    }
}
