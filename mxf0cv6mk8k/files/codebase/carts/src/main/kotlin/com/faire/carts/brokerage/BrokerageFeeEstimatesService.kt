package com.faire.carts.brokerage

import com.faire.api.requireRequestNotNull
import com.faire.carts.BrokerageFeeEvent
import com.faire.carts.persistence.DbCartBrokerageFeeEstimate
import com.faire.carts.proto.SetBrokerageFeeEstimatesRequest
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class BrokerageFeeEstimatesService @Inject constructor(
    private val dbBrokerageFeeEstimateFactory: DbCartBrokerageFeeEstimate.Factory,
    private val transactor: Transactor,
) {

    /**
     * Upserts brokerage fee estimates into the carts replica DB.
     */
    fun setBrokerageFeeEstimates(
        request: SetBrokerageFeeEstimatesRequest,
    ) {
        val estimates = request.estimates
        if (estimates.isEmpty()) {
            return
        }

        transactor.callPrimary { session ->
            val events = estimates.map { estimate ->
                val token = requireRequestNotNull(estimate.token) { "token" }
                val cartToken = requireRequestNotNull(estimate.cartToken) { "cartToken" }
                val brandToken = requireRequestNotNull(estimate.brandToken) { "brandToken" }
                val sourceVersion = requireRequestNotNull(estimate.sourceVersion) { "sourceVersion" }
                val cartItemsHash = requireRequestNotNull(estimate.cartItemsHash) { "cartItemsHash" }
                val expectedFee = requireRequestNotNull(estimate.expectedFee) { "expectedFee" }
                val source = requireRequestNotNull(estimate.source) { "source" }
                val isDeferred = requireRequestNotNull(estimate.isDeferred) { "isDeferred" }
                val lastEstimatedAt = requireRequestNotNull(estimate.lastEstimatedAt) { "lastEstimatedAt" }
                val amountCents = requireRequestNotNull(expectedFee.amountCents) { "expectedFee.amountCents" }
                val currency = requireRequestNotNull(expectedFee.currency) { "expectedFee.currency" }

                BrokerageFeeEvent(
                    token = token.toToken(),
                    cartToken = cartToken.toToken(),
                    brandToken = brandToken.toToken(),
                    sourceVersion = sourceVersion,
                    cartItemsHash = cartItemsHash,
                    estimatedBrokerageFeeMinor = amountCents,
                    currency = currency.toCurrencyUnit()!!,
                    source = source,
                    isDeferred = isDeferred,
                    lastEstimatedAt = DateTime(lastEstimatedAt),
                )
            }

            dbBrokerageFeeEstimateFactory.syncOrCreate(session, events)
        }
    }
}
