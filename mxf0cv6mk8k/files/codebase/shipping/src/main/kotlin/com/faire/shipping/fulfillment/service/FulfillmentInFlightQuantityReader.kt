package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.orders.brand_orders.BrandOrderStateConstants
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestItemQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_FLIGHT_LOOKBACK_DAYS = 365

private val FINISHED_BRAND_ORDER_STATES = BrandOrderStateConstants.SHIPPED_ORDER_STATES + BrandOrder.State.CANCELED

internal data class FulfillmentInFlightCases(
    val normalCases: Long = 0L,
    val exceptionCases: Long = 0L,
) {
    val totalCases: Long
        get() = normalCases + exceptionCases
}

/**
 * Sums the cases in flight for each vendor match, split into normal and VENDOR_EXCEPTION requests.
 * In flight means regular items on requests pushed to ShipBob with no linked shipment yet, whose brand order is not
 * shipped, delivered or canceled. ShipBob already took these cases out of its free count while Faire still holds them
 * committed, so the sync adds them back. Only items created in the last 365 days count, because the stuck order job
 * reconciles older unshipped orders.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInFlightQuantityReader @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
) {
    fun sumUnshippedCasesByVendorMatch(
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases> {
        if (vendorMatchTokens.isEmpty()) {
            return mapOf()
        }
        return transactor.callReplicaReadOnly { session -> sumInFlight(session, vendorMatchTokens) }
    }

    private fun sumInFlight(
        session: ReadSession,
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases> {
        val quantities = FulfillmentRequestItemQueries.sumPushedUnshippedQuantitiesByRequest(
            session = session,
            vendorMatchTokens = vendorMatchTokens,
            createdAtOrAfter = clock.currentDateTime().minusDays(IN_FLIGHT_LOOKBACK_DAYS),
        )

        val requests = FulfillmentRequestQueries.findByTokens(session, quantities.mapToSet { it.requestToken })
        val brandOrderTokenByRequestToken = requests
            .mapNotNull { request ->
                request.sourceOrderReferenceId?.toTokenOrNull<BRAND_ORDER>()?.let { request.token to it }
            }
            .toMap()
        val finishedBrandOrderTokens = ShippingBrandOrderViewQueries
            .findByTokens(session, brandOrderTokenByRequestToken.values)
            .filter { it.state in FINISHED_BRAND_ORDER_STATES }
            .mapToSet { it.token }
        val exceptionRequestTokens = requests
            .filter { it.fulfillmentStatus == FulfillmentStatus.VENDOR_EXCEPTION }
            .mapToSet { it.token }

        return quantities
            .filter { brandOrderTokenByRequestToken[it.requestToken] !in finishedBrandOrderTokens }
            .groupingBy { it.vendorMatchToken }
            .fold(FulfillmentInFlightCases()) { cases, item ->
                if (item.requestToken in exceptionRequestTokens) {
                    cases.copy(exceptionCases = cases.exceptionCases + item.quantity)
                } else {
                    cases.copy(normalCases = cases.normalCases + item.quantity)
                }
            }
    }
}
