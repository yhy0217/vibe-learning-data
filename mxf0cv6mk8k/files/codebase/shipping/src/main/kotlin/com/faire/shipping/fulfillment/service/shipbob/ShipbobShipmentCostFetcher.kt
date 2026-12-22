package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentCost
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentCostResolver.Resolution
import com.faire.vendor.shipbob.models.ShipbobSearchTransactionsRequest
import com.faire.vendor.shipbob.models.ShipbobTransaction
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobShipmentCostFetcher @Inject constructor(
    private val shipbobTransactionsClient: ShipbobTransactionsClient,
    private val settings: Settings,
    private val clock: Clock,
) {

    /**
     * Fetches shipping charges for [shipmentIds] from a single ShipBob order / Faire fulfillment request. Should only
     * be called with shipment IDs from a single order, as any failure 400's the entire lookup.
     */
    fun fetchShipmentCosts(shipmentIds: List<Int>): Map<Int, ShipbobShipmentCost> {
        return fetchShipmentCosts(
            shipmentIds = shipmentIds.map { it.toLong() },
            onMissing = OnMissing.Fail,
        ).mapKeys { it.key.toInt() }
    }

    /**
     * Unlike [fetchShipmentCosts], omits shipments whose billing data is not yet posted instead of failing.
     */
    fun fetchAvailableShipmentCosts(shipmentIds: List<Long>): Map<Long, ShipbobShipmentCost> {
        return fetchShipmentCosts(shipmentIds, OnMissing.Omit)
    }

    fun fetchShipmentCostOrNull(shipmentId: Long): ShipbobShipmentCost? = resolveShipment(shipmentId).toCostOrNull()

    fun fetchShipmentBilling(shipmentIds: List<Long>): Map<Long, Resolution> {
        if (shipmentIds.isEmpty()) {
            return mapOf()
        }

        if (settings.get(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820)) {
            return resolveShipmentsBatched(shipmentIds)
        }

        return shipmentIds.associateWith { resolveShipment(it) }
    }

    private enum class OnMissing { Fail, Omit }

    private fun fetchShipmentCosts(
        shipmentIds: List<Long>,
        onMissing: OnMissing,
    ): Map<Long, ShipbobShipmentCost> {
        if (shipmentIds.isEmpty()) {
            return mapOf()
        }

        if (settings.get(ENABLE_SHIPBOB_BATCH_TRANSACTIONS_QUERY_260820)) {
            val costsByShipmentId = fetchShippingCostsByShipmentIdBatched(shipmentIds)
            return when (onMissing) {
                OnMissing.Omit -> costsByShipmentId
                OnMissing.Fail -> requireShipmentCosts(shipmentIds, costsByShipmentId)
            }
        }

        return fetchShippingCostsByShipmentIdSequentially(shipmentIds, onMissing)
    }

    /**
     * Fails on the first shipment ID with no billing data. Should only be called from the scope of a single ShipBob
     * order, as any failure causes a 400 to throw.
     */
    private fun requireShipmentCosts(
        shipmentIds: List<Long>,
        costsByShipmentId: Map<Long, ShipbobShipmentCost>,
    ): Map<Long, ShipbobShipmentCost> {
        val costs = mutableMapOf<Long, ShipbobShipmentCost>()

        for (shipmentId in shipmentIds) {
            val cost = costsByShipmentId[shipmentId] ?: throwMissingBilling(shipmentId)
            costs[shipmentId] = cost
        }

        return costs
    }

    private fun fetchShippingCostsByShipmentIdSequentially(
        shipmentIds: List<Long>,
        onMissing: OnMissing,
    ): Map<Long, ShipbobShipmentCost> {
        val costs = mutableMapOf<Long, ShipbobShipmentCost>()

        for (shipmentId in shipmentIds) {
            val cost = fetchShipmentCostOrNull(shipmentId)
            if (cost != null) {
                costs[shipmentId] = cost
            } else if (onMissing == OnMissing.Fail) {
                throwMissingBilling(shipmentId)
            }
        }

        return costs
    }

    private fun throwMissingBilling(shipmentId: Long): Nothing {
        logger.warn(
            "Billing data not yet available from ShipBob",
            mapOf("shipmentId" to shipmentId.toString()),
        )
        // Returning 400 triggers ShipBob's webhook retry schedule (8 attempts over 27+ hours)
        throw badRequest("Billing data not yet available for shipment $shipmentId")
    }

    private fun fetchShippingCostsByShipmentIdBatched(shipmentIds: List<Long>): Map<Long, ShipbobShipmentCost> {
        return resolveShipmentsBatched(shipmentIds).mapNotNull { (shipmentId, resolution) ->
            resolution.toCostOrNull()?.let { shipmentId to it }
        }.toMap()
    }

    private fun resolveShipmentsBatched(shipmentIds: List<Long>): Map<Long, Resolution> {
        val transactionsByShipmentId = searchShippingTransactions(shipmentIds).groupBy { it.referenceId }

        return shipmentIds.associateWith { shipmentId ->
            ShipbobShipmentCostResolver.resolve(shipmentId, transactionsByShipmentId[shipmentId.toString()].orEmpty())
        }
    }

    private fun resolveShipment(shipmentId: Long): Resolution {
        val transactionsResponse = shipbobTransactionsClient.searchTransactions(
            searchTransactionsRequest(listOf(shipmentId), pageSize = null),
        )

        return ShipbobShipmentCostResolver.resolve(
            shipmentId = shipmentId,
            transactions = transactionsResponse.items.orEmpty(),
            hasMoreTransactions = transactionsResponse.next != null,
        )
    }

    private fun searchShippingTransactions(shipmentIds: List<Long>): List<ShipbobTransaction> {
        val request = searchTransactionsRequest(shipmentIds, pageSize = TRANSACTIONS_PAGE_SIZE)

        val transactions = mutableListOf<ShipbobTransaction>()
        var cursor: String? = null
        do {
            val response = when (cursor) {
                null -> shipbobTransactionsClient.searchTransactions(request)
                else -> shipbobTransactionsClient.searchTransactions(cursor)
            }
            transactions.addAll(response.items.orEmpty())
            cursor = response.next
        } while (cursor != null)

        return transactions
    }

    private fun searchTransactionsRequest(shipmentIds: List<Long>, pageSize: Int?): ShipbobSearchTransactionsRequest {
        val now = clock.currentDateTime()
        return ShipbobSearchTransactionsRequest(
            fromDate = now.minusDays(TRANSACTIONS_LOOKBACK_DAYS).toString(),
            toDate = now.toString(),
            referenceIds = shipmentIds.map { it.toString() },
            referenceTypes = listOf("Shipment"),
            transactionFees = ShipbobShipmentCostResolver.transactionFees,
            transactionTypes = ShipbobShipmentCostResolver.transactionTypes,
            pageSize = pageSize,
        )
    }

    private fun Resolution.toCostOrNull(): ShipbobShipmentCost? = when (this) {
        Resolution.Unbilled -> null
        is Resolution.Billed -> cost
        is Resolution.Unusable -> error(reason)
    }

    companion object {
        internal const val TRANSACTIONS_PAGE_SIZE = 100
        private const val TRANSACTIONS_LOOKBACK_DAYS = 90
    }
}
